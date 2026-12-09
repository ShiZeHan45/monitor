package com.szh.monitor.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.szh.monitor.config.SQLConfig;
import com.szh.monitor.entity.MsgSendLog;
import com.szh.monitor.entity.SqlFileNotify;
import com.szh.monitor.mapper.MsgSendLogMapper;
import com.szh.monitor.service.SqlFileNotifyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class MonitorControllerTest {

    @Mock
    private MsgSendLogMapper msgSendLogMapper;

    @Mock
    private SqlFileNotifyService sqlFileNotifyService;

    private MockMvc mvc;

    @TempDir
    Path sqlDirectory;

    @BeforeEach
    void setUp() throws Exception {
        Files.createFile(sqlDirectory.resolve("a.sql"));
        MonitorController controller = new MonitorController();
        SQLConfig sqlConfig = new SQLConfig();
        sqlConfig.setSqlAbsoluteDir(sqlDirectory.toString());
        ReflectionTestUtils.setField(controller, "sqlConfig", sqlConfig);
        ReflectionTestUtils.setField(controller, "msgSendLogMapper", msgSendLogMapper);
        ReflectionTestUtils.setField(controller, "sqlFileNotifyService", sqlFileNotifyService);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void pushRecordsShouldAcceptNotifyTypeAndNotifyUserFilters() throws Exception {
        Page<MsgSendLog> page = new Page<>(1, 10);
        page.setRecords(Collections.emptyList());
        when(msgSendLogMapper.selectPage(any(), any())).thenReturn(page);

        mvc.perform(get("/api/push-records")
                        .param("notifyType", "SQL")
                        .param("notifyUser", "zhangsan"))
                .andExpect(status().isOk());

        verify(msgSendLogMapper).selectPage(any(), any());
    }

    @Test
    void getSqlFileNotifyListShouldReturnConfigs() throws Exception {
        SqlFileNotify n = new SqlFileNotify();
        n.setSqlFileName("a.sql");
        n.setNotifyUsers("u1,u2");
        when(sqlFileNotifyService.listAll()).thenReturn(Arrays.asList(n));

        mvc.perform(get("/api/sql-files/notify"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sqlFileName").value("a.sql"))
                .andExpect(jsonPath("$[0].notifyUsers").value("u1,u2"));
    }

    @Test
    void putSqlFileNotifyShouldSaveConfig() throws Exception {
        mvc.perform(put("/api/sql-files/a.sql/notify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyUsers\":\"u1,u2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(sqlFileNotifyService).saveNotify("a.sql", "u1,u2");
    }

    @Test
    void putSqlFileNotifyShouldRejectNonSqlFilename() throws Exception {
        mvc.perform(put("/api/sql-files/a.txt/notify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyUsers\":\"u1\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(sqlFileNotifyService);
    }
}
