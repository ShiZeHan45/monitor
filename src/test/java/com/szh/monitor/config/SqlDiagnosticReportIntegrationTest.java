package com.szh.monitor.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.szh.monitor.controller.MonitorController;
import com.szh.monitor.controller.SqlDiagnosticReportController;
import com.szh.monitor.mapper.SqlDiagnosticReportMapper;
import com.szh.monitor.mapper.SqlFileNotifyMapper;
import com.szh.monitor.service.impl.SqlDiagnosticFiles;
import com.szh.monitor.service.impl.SqlDiagnosticReportService;
import com.szh.monitor.service.impl.SqlFileNotifyServiceImp;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SqlDiagnosticReportIntegrationTest {
    @TempDir
    Path directory;

    @Test
    void migratesExistingNotifyConfigAndServesPrivateMultiScriptSnapshot() throws Exception {
        DataSource source = new DriverManagerDataSource("jdbc:sqlite:" + directory.resolve("legacy.db"));
        JdbcTemplate db = new JdbcTemplate(source);
        db.execute("CREATE TABLE sql_file_notify (id INTEGER PRIMARY KEY, sql_file_name TEXT UNIQUE, "
                + "notify_users TEXT, create_time TIMESTAMP, update_time TIMESTAMP)");
        db.update("INSERT INTO sql_file_notify (sql_file_name,notify_users) VALUES ('warn.sql','ann')");
        SQLiteDataSourceConfig sqlite = new SQLiteDataSourceConfig();
        sqlite.dataSourceInitializer(source).afterPropertiesSet();
        sqlite.dataSourceInitializer(source).afterPropertiesSet();
        SqlSessionFactory factory = sqlite.sqliteSqlSessionFactory(source, new MybatisPlusConfig().mybatisPlusInterceptor());
        factory.getConfiguration().addMapper(SqlFileNotifyMapper.class);
        factory.getConfiguration().addMapper(SqlDiagnosticReportMapper.class);
        SqlSessionTemplate session = sqlite.sqlSessionTemplate(factory);

        SQLConfig config = new SQLConfig();
        config.setSqlAbsoluteDir(directory.toString());
        SqlDiagnosticFiles files = new SqlDiagnosticFiles(config);
        SqlDiagnosticReportService reports = new SqlDiagnosticReportService(files,
                session.getMapper(SqlDiagnosticReportMapper.class), new ObjectMapper(), "http://192.168.199.85/");
        SqlFileNotifyServiceImp notifications = new SqlFileNotifyServiceImp();
        ReflectionTestUtils.setField(notifications, "sqlFileNotifyMapper", session.getMapper(SqlFileNotifyMapper.class));
        assertEquals("ann", notifications.getByFileName("warn.sql").getNotifyUsers());

        Files.createFile(directory.resolve("warn.sql"));
        String initialSql = "select '排查明细';\n";
        Files.write(directory.resolve("明细.sql"), initialSql.getBytes(StandardCharsets.UTF_8));
        Files.write(directory.resolve("count.sql"), "select count(*) from example;".getBytes(StandardCharsets.UTF_8));
        MonitorController settings = new MonitorController();
        ReflectionTestUtils.setField(settings, "sqlConfig", config);
        ReflectionTestUtils.setField(settings, "sqlFileNotifyService", notifications);
        ReflectionTestUtils.setField(settings, "sqlDiagnosticFiles", files);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(settings, new SqlDiagnosticReportController(reports)).build();
        String settingsPath = "/api/sql-files/warn.sql/notify";
        mvc.perform(put(settingsPath).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyUsers\":\"ann\",\"diagnosticFiles\":[\"明细.sql\",\"count.sql\",\"count.sql\"]}"))
                .andExpect(status().isOk());
        assertEquals(Arrays.asList("明细.sql", "count.sql"), notifications.getByFileName("warn.sql").getDiagnosticFiles());
        mvc.perform(get("/api/sql-files/notify")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].diagnosticFiles[1]").value("count.sql"));

        // 修改旧版客户端的人名字段不能覆盖新配置。
        notifications.saveNotify("warn.sql", "");
        assertEquals(Arrays.asList("明细.sql", "count.sql"), notifications.getByFileName("warn.sql").getDiagnosticFiles());
        mvc.perform(put(settingsPath).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyUsers\":\"ann\",\"diagnosticFiles\":[\"missing.sql\"]}"))
                .andExpect(status().isBadRequest());

        String link = reports.publish("测试生产", notifications.getByFileName("warn.sql").getDiagnosticFiles());
        assertFalse(link.contains("明细.sql"));
        String token = link.substring(link.indexOf("?id=") + 4);
        Files.write(directory.resolve("明细.sql"), "select 'edited';".getBytes(StandardCharsets.UTF_8));
        mvc.perform(get("/api/sql-diagnostics/" + token))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.environmentName").value("测试生产"))
                .andExpect(jsonPath("$.scripts[0].content").value(initialSql))
                .andExpect(jsonPath("$.scripts[1].fileName").value("count.sql"));
        mvc.perform(get("/api/sql-diagnostics/bad")).andExpect(status().isNotFound());
        db.update("UPDATE sql_diagnostic_report SET expires_at=0 WHERE token=?", token);
        mvc.perform(get("/api/sql-diagnostics/" + token)).andExpect(status().isNotFound());
        reports.clearExpired();
        assertEquals(Integer.valueOf(0), db.queryForObject("SELECT count(*) FROM sql_diagnostic_report", Integer.class));
    }
}
