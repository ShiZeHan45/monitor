package com.szh.monitor.config;

import com.szh.monitor.controller.SqlFileMaintenanceController;
import com.szh.monitor.entity.PushRecipient;
import com.szh.monitor.mapper.MsgSendLogMapper;
import com.szh.monitor.mapper.PushRecipientMapper;
import com.szh.monitor.mapper.SqlExecuteRuleMapper;
import com.szh.monitor.mapper.SqlFileNotifyMapper;
import com.szh.monitor.mapper.SqlFileRoleMapper;
import com.szh.monitor.service.impl.PushRecipientDirectory;
import com.szh.monitor.service.impl.SqlDiagnosticFiles;
import com.szh.monitor.service.impl.SqlFileMaintenance;
import com.szh.monitor.service.impl.SqlFileNotifyServiceImp;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SqlFileMaintenanceIntegrationTest {
    @TempDir
    Path directory;

    @Test
    void separatesFilesAndSavesSqlAndNotificationSettingsTogether() throws Exception {
        DataSource dataSource = new DriverManagerDataSource("jdbc:sqlite:" + directory.resolve("monitor.db"));
        SQLiteDataSourceConfig config = new SQLiteDataSourceConfig();
        config.dataSourceInitializer(dataSource).afterPropertiesSet();
        SqlSessionFactory factory = config.sqliteSqlSessionFactory(dataSource, new MybatisPlusConfig().mybatisPlusInterceptor());
        factory.getConfiguration().addMapper(SqlFileRoleMapper.class);
        factory.getConfiguration().addMapper(SqlExecuteRuleMapper.class);
        factory.getConfiguration().addMapper(SqlFileNotifyMapper.class);
        factory.getConfiguration().addMapper(MsgSendLogMapper.class);
        factory.getConfiguration().addMapper(PushRecipientMapper.class);
        SqlSessionTemplate session = config.sqlSessionTemplate(factory);
        SqlFileNotifyMapper metadata = session.getMapper(SqlFileNotifyMapper.class);
        PushRecipientDirectory people = new PushRecipientDirectory(session.getMapper(PushRecipientMapper.class), metadata,
                session.getMapper(MsgSendLogMapper.class));
        PushRecipient recipient = people.create("测试值班", "13000000001");
        SqlFileNotifyServiceImp notifications = new SqlFileNotifyServiceImp();
        ReflectionTestUtils.setField(notifications, "sqlFileNotifyMapper", metadata);
        ReflectionTestUtils.setField(notifications, "directory", people);

        SQLConfig props = new SQLConfig();
        props.setSqlAbsoluteDir(directory.toString());
        SqlFileMaintenance maintenance = new SqlFileMaintenance(props, session.getMapper(SqlExecuteRuleMapper.class),
                session.getMapper(SqlFileRoleMapper.class), notifications, new SqlDiagnosticFiles(props),
                new DataSourceTransactionManager(dataSource));
        JdbcTemplate db = new JdbcTemplate(dataSource);
        byte[] original = "select 1;".getBytes(StandardCharsets.UTF_8);
        Path monitor = Files.write(directory.resolve("monitor.sql"), original);
        Files.write(directory.resolve("scheduled-detail.sql"), original);
        Files.write(directory.resolve("old-detail.sql"), original);
        Files.write(directory.resolve("draft.sql"), original);
        db.update("INSERT INTO sql_execute_rule(environment_name, sql_file_name) "
                + "VALUES ('test','monitor.sql'),('test','scheduled-detail.sql')");
        notifications.saveSelection("monitor.sql", "", Collections.emptyList(),
                Arrays.asList("old-detail.sql", "scheduled-detail.sql"));
        maintenance.upload("new-detail.sql", "DIAGNOSTIC", new ByteArrayInputStream(original));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SqlFileMaintenanceController(maintenance)).build();
        mvc.perform(get("/api/sql-files/catalog").param("role", "CHECK"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].fileName",
                        containsInAnyOrder("monitor.sql", "scheduled-detail.sql", "draft.sql")));
        mvc.perform(get("/api/sql-files/catalog").param("role", "DIAGNOSTIC"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].fileName",
                        containsInAnyOrder("old-detail.sql", "new-detail.sql")));
        mvc.perform(put("/api/sql-files/monitor.sql/edit").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"content\":\"select 2;\",\"role\":\"CHECK\",\"recipientIds\":[" + recipient.getId() + "],"
                                + "\"diagnosticFiles\":[\"new-detail.sql\",\"scheduled-detail.sql\"]}"))
                .andExpect(status().isOk());
        assertEquals("select 2;", fileText(monitor));
        assertEquals(recipient.getId().toString(), notifications.getByFileName("monitor.sql").getRecipientIds());
        assertEquals(Arrays.asList("new-detail.sql", "scheduled-detail.sql"), notifications.getByFileName("monitor.sql").getDiagnosticFiles());
        mvc.perform(put("/api/sql-files/monitor.sql/edit").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"content\":\"select 3;\",\"role\":\"DIAGNOSTIC\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/sql-files/monitor.sql/edit").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"content\":\"select 4;\",\"role\":\"CHECK\",\"diagnosticFiles\":[\"draft.sql\"]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/sql-files/monitor.sql/edit").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"content\":\"select 5;\",\"role\":\"CHECK\",\"recipientIds\":[9999]}"))
                .andExpect(status().isBadRequest());
        assertEquals("select 2;", fileText(monitor));
        assertEquals(recipient.getId().toString(), notifications.getByFileName("monitor.sql").getRecipientIds());
        mvc.perform(put("/api/sql-files/draft.sql/edit").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"content\":\"select 6;\",\"role\":\"DIAGNOSTIC\"}"))
                .andExpect(status().isOk());
        assertNull(notifications.getByFileName("draft.sql"));
        mvc.perform(get("/api/sql-files/catalog").param("role", "CHECK"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].fileName",
                        containsInAnyOrder("monitor.sql", "scheduled-detail.sql")));
    }

    private String fileText(Path file) throws Exception {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
