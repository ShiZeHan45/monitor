package com.szh.monitor.config;

import com.szh.monitor.controller.MonitorController;
import com.szh.monitor.mapper.MsgSendLogMapper;
import com.szh.monitor.mapper.SqlFileNotifyMapper;
import com.szh.monitor.service.impl.SqlFileNotifyServiceImp;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.sql.DataSource;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SqlNotificationIntegrationTest {
    @TempDir
    Path directory;

    @Test
    void upgradesOldDatabaseAndFiltersBeforePaginating() throws Exception {
        DataSource dataSource = new DriverManagerDataSource("jdbc:sqlite:" + directory.resolve("legacy.db"));
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE msg_send_log (id INTEGER PRIMARY KEY, content TEXT, send_webhook TEXT, "
                + "msg_type TEXT, environment_name TEXT, create_time TIMESTAMP, send_date TIMESTAMP, send_status INTEGER)");
        jdbc.update("INSERT INTO msg_send_log (id,msg_type) VALUES (1,'text'), (2,'markdown')");

        SQLiteDataSourceConfig config = new SQLiteDataSourceConfig();
        config.dataSourceInitializer(dataSource).afterPropertiesSet();
        assertEquals("SQL", jdbc.queryForObject("SELECT notify_type FROM msg_send_log WHERE id=1", String.class));
        assertEquals("LOG", jdbc.queryForObject("SELECT notify_type FROM msg_send_log WHERE id=2", String.class));
        assertNull(jdbc.queryForObject("SELECT notify_users FROM msg_send_log WHERE id=1", String.class));

        jdbc.update("INSERT INTO grafana_data_source (id,environment_name) VALUES (1,'west'),(2,'east')");
        jdbc.update("INSERT INTO grafana_monitor_rule (id,data_source_id,name,last_ts,last_time) "
                + "VALUES (1,1,'same',1781000000000,'latest'),(2,2,'same',0,NULL)");
        jdbc.update("INSERT INTO log_collect_time_info (environment_name,rule_name,last_ts,last_time) "
                + "VALUES ('west','same',1780500000000,'west-old'),('east','same',1780000000000,'east-old')");
        jdbc.update("INSERT INTO msg_send_log (id,msg_type,notify_type,notify_users,create_time) VALUES "
                + "(3,'text','SQL','anna','2026-07-01T12:00:00'), "
                + "(4,'text','SQL','other,ann','2026-07-01T12:00:00'), "
                + "(5,'text','SQL','ann,12345678901','2026-07-01T12:00:00')");
        config.dataSourceInitializer(dataSource).afterPropertiesSet();
        assertEquals("latest", jdbc.queryForObject("SELECT last_time FROM grafana_monitor_rule WHERE id=1", String.class));
        assertEquals("east-old", jdbc.queryForObject("SELECT last_time FROM grafana_monitor_rule WHERE id=2", String.class));
        assertEquals("ann,12345678901", jdbc.queryForObject("SELECT notify_users FROM msg_send_log WHERE id=5", String.class));

        SqlSessionFactory factory = config.sqliteSqlSessionFactory(dataSource, new MybatisPlusConfig().mybatisPlusInterceptor());
        factory.getConfiguration().addMapper(MsgSendLogMapper.class);
        factory.getConfiguration().addMapper(SqlFileNotifyMapper.class);
        SqlSessionTemplate template = config.sqlSessionTemplate(factory);
        MonitorController controller = new MonitorController();
        ReflectionTestUtils.setField(controller, "msgSendLogMapper", template.getMapper(MsgSendLogMapper.class));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

        mvc.perform(get("/api/push-records").param("notifyType", "SQL").param("notifyUser", "ann").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.pages").value(2)).andExpect(jsonPath("$.records[0].id").value(5));
        mvc.perform(get("/api/push-records").param("notifyType", "SQL").param("notifyUser", "ann")
                        .param("page", "2").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.current").value(2)).andExpect(jsonPath("$.records[0].id").value(4));
        mvc.perform(get("/api/push-records").param("notifyType", "LOG"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.records[0].id").value(2));
        mvc.perform(get("/api/push-records").param("notifyType", "LOG").param("notifyUser", "ann"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));

        SqlFileNotifyServiceImp service = new SqlFileNotifyServiceImp();
        ReflectionTestUtils.setField(service, "sqlFileNotifyMapper", template.getMapper(SqlFileNotifyMapper.class));
        service.saveNotify("example.sql", "ann");
        Long id = service.getByFileName("example.sql").getId();
        service.saveNotify("example.sql", "anna,12345678901");
        assertEquals(id, service.getByFileName("example.sql").getId());
        assertEquals("anna,12345678901", service.getByFileName("example.sql").getNotifyUsers());
        service.saveNotify("example.sql", "");
        assertNull(service.getByFileName("example.sql"));
    }
}
