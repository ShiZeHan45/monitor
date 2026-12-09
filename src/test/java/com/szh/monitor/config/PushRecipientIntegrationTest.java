package com.szh.monitor.config;

import com.szh.monitor.controller.MonitorController;
import com.szh.monitor.controller.PushRecipientController;
import com.szh.monitor.entity.MsgSendLog;
import com.szh.monitor.entity.PushRecipient;
import com.szh.monitor.entity.SqlFileNotify;
import com.szh.monitor.enums.MsgType;
import com.szh.monitor.form.MsgForm;
import com.szh.monitor.mapper.MsgSendLogMapper;
import com.szh.monitor.mapper.PushRecipientMapper;
import com.szh.monitor.mapper.SqlFileNotifyMapper;
import com.szh.monitor.service.impl.PushRecipientDirectory;
import com.szh.monitor.service.impl.SqlDiagnosticFiles;
import com.szh.monitor.service.impl.SqlFileNotifyServiceImp;
import com.szh.monitor.util.PushContactSnapshot;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PushRecipientIntegrationTest {
    @TempDir
    Path directory;

    @Test
    void linksLegacyNumbersAndKeepsDisplayAndFilteringStableWhenDirectoryChanges() throws Exception {
        DataSource source = new DriverManagerDataSource("jdbc:sqlite:" + directory.resolve("old.db"));
        JdbcTemplate db = new JdbcTemplate(source);
        db.execute("CREATE TABLE sql_file_notify(id INTEGER PRIMARY KEY, sql_file_name TEXT UNIQUE, "
                + "notify_users TEXT, create_time TIMESTAMP, update_time TIMESTAMP)");
        db.execute("CREATE TABLE msg_send_log(id INTEGER PRIMARY KEY, content TEXT, send_webhook TEXT, "
                + "msg_type TEXT, environment_name TEXT, create_time TIMESTAMP, send_date TIMESTAMP, send_status INTEGER, "
                + "notify_type TEXT, notify_users TEXT)");
        db.update("INSERT INTO sql_file_notify(sql_file_name,notify_users) VALUES ('alert.sql','13000000001,legacy_user')");
        db.update("INSERT INTO msg_send_log(id,msg_type,notify_type,notify_users) VALUES "
                + "(1,'text','SQL','13000000002,13000000001'), (2,'text','SQL','13000000000'), (3,'markdown','LOG',NULL)");

        SQLiteDataSourceConfig sqlite = new SQLiteDataSourceConfig();
        sqlite.dataSourceInitializer(source).afterPropertiesSet();
        sqlite.dataSourceInitializer(source).afterPropertiesSet();
        SqlSessionFactory factory = sqlite.sqliteSqlSessionFactory(source, new MybatisPlusConfig().mybatisPlusInterceptor());
        factory.getConfiguration().addMapper(PushRecipientMapper.class);
        factory.getConfiguration().addMapper(SqlFileNotifyMapper.class);
        factory.getConfiguration().addMapper(MsgSendLogMapper.class);
        SqlSessionTemplate template = sqlite.sqlSessionTemplate(factory);
        MsgSendLogMapper logs = template.getMapper(MsgSendLogMapper.class);
        SqlFileNotifyMapper files = template.getMapper(SqlFileNotifyMapper.class);
        PushRecipientDirectory people = new PushRecipientDirectory(template.getMapper(PushRecipientMapper.class), files, logs);
        PushRecipient first = people.create("值班甲", "13000000001");
        PushRecipient second = people.create("值班乙", "13000000002");

        SQLConfig config = new SQLConfig();
        config.setSqlAbsoluteDir(directory.toString());
        Files.createFile(directory.resolve("alert.sql"));
        Files.write(directory.resolve("check.sql"), "select 1;".getBytes(StandardCharsets.UTF_8));
        SqlFileNotifyServiceImp notifications = new SqlFileNotifyServiceImp();
        ReflectionTestUtils.setField(notifications, "sqlFileNotifyMapper", files);
        ReflectionTestUtils.setField(notifications, "directory", people);
        SqlFileNotify linked = notifications.getByFileName("alert.sql");
        assertEquals(first.getId().toString(), linked.getRecipientIds());
        assertEquals("legacy_user", linked.getNotifyUsers());
        assertEquals("13000000002,13000000001", logs.selectById(1L).getNotifyUsers());

        MonitorController monitor = new MonitorController();
        ReflectionTestUtils.setField(monitor, "msgSendLogMapper", logs);
        ReflectionTestUtils.setField(monitor, "sqlConfig", config);
        ReflectionTestUtils.setField(monitor, "sqlFileNotifyService", notifications);
        ReflectionTestUtils.setField(monitor, "sqlDiagnosticFiles", new SqlDiagnosticFiles(config));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(monitor, new PushRecipientController(people)).build();
        mvc.perform(post("/api/push-recipients").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"重复人员\",\"mobile\":\"13000000001\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(delete("/api/push-recipients/" + first.getId())).andExpect(status().isConflict());
        mvc.perform(put("/api/sql-files/alert.sql/notify").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyUsers\":\"\",\"recipientIds\":[" + first.getId() + "," + second.getId()
                                + "],\"diagnosticFiles\":[\"check.sql\"]}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/push-recipients/" + first.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"新名称\",\"mobile\":\"13000000003\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mobile").value("13000000003"));

        MsgForm outgoing = people.resolve(MsgForm.builder(MsgType.ERROR, "预警", "测试"),
                Collections.singletonList(notifications.getByFileName("alert.sql")));
        assertEquals(Arrays.asList("13000000003", "13000000002"), outgoing.getNotifyUsers());
        assertEquals(Collections.singletonList("check.sql"), outgoing.getDiagnosticFiles());
        assertEquals(Arrays.asList("新名称", "值班乙"), PushContactSnapshot.display(String.join(",", outgoing.getNotifyUsers()),
                PushContactSnapshot.capture(outgoing.getNotifyContacts())));

        // 通过 ID 过滤，换号前的发送记录仍属于原人员，且仍展示原名称。
        mvc.perform(get("/api/push-records").param("recipientId", first.getId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.records[0].id").value(1))
                .andExpect(jsonPath("$.records[0].notifyNames[0]").value("值班乙"))
                .andExpect(jsonPath("$.records[0].notifyNames[1]").value("值班甲"));
        mvc.perform(get("/api/push-records").param("notifyType", "LOG"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.records[0].notifyNames").isEmpty());
        notifications.saveNotify("alert.sql", "");
        assertEquals(first.getId() + "," + second.getId(), notifications.getByFileName("alert.sql").getRecipientIds());
        notifications.saveSelection("alert.sql", "", Collections.emptyList(), Collections.emptyList());
        assertNull(notifications.getByFileName("alert.sql"));
        mvc.perform(delete("/api/push-recipients/" + first.getId())).andExpect(status().isNoContent());
        MsgSendLog old = logs.selectById(1L);
        assertEquals(Arrays.asList("值班乙", "值班甲"),
                PushContactSnapshot.display(old.getNotifyUsers(), old.getNotifyContactSnapshot()));
    }
}
