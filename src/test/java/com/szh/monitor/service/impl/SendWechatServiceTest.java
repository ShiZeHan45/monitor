package com.szh.monitor.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.szh.monitor.config.BaseConfig;
import com.szh.monitor.entity.MsgSendLog;
import com.szh.monitor.enums.MsgType;
import com.szh.monitor.form.MsgForm;
import com.szh.monitor.form.WechatMessage;
import com.szh.monitor.service.MsgSendLogService;
import com.szh.monitor.service.SystemConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SendWechatServiceTest {

    @Mock
    private RestTemplate restTemplate;

    @Mock
    private MsgSendLogService sendLogService;

    @Mock
    private SystemConfigService systemConfigService;

    @Mock
    private BaseConfig baseConfig;

    private SendWechatService service;

    @BeforeEach
    void setUp() {
        service = new SendWechatService(restTemplate);
        ReflectionTestUtils.setField(service, "baseConfig", baseConfig);
        ReflectionTestUtils.setField(service, "sendLogService", sendLogService);
        ReflectionTestUtils.setField(service, "systemConfigService", systemConfigService);
    }

    private void stubAlwaysPushWindow() {
        // quietStart=24, quietEnd=0：任何小时都不落在静默区间
        when(systemConfigService.getQuietStartHour()).thenReturn(24);
        when(systemConfigService.getQuietEndHour()).thenReturn(0);
    }

    @Test
    void sendMsgShouldSplitMentionedUsersAndStoreNotifyInfo() {
        stubAlwaysPushWindow();

        MsgForm form = MsgForm.builder(MsgType.ERROR, "SQL预警通知", "郑州生产");
        form.webhook("http://wh");
        form.notifyUsers("zhangsan,13800138000");
        service.sendMsg(form, sb -> sb.append("文件: a.sql"));

        ArgumentCaptor<WechatMessage> msgCap = ArgumentCaptor.forClass(WechatMessage.class);
        verify(restTemplate).postForEntity(eq("http://wh"), msgCap.capture(), eq(String.class));
        assertEquals("text", msgCap.getValue().getMsgtype());
        assertEquals(Arrays.asList("zhangsan"), msgCap.getValue().getText().getMentionedList());
        assertEquals(Arrays.asList("13800138000"), msgCap.getValue().getText().getMentionedMobileList());

        JsonNode payload = new ObjectMapper().valueToTree(msgCap.getValue());
        assertEquals("zhangsan", payload.path("text").path("mentioned_list").get(0).asText());
        assertEquals("13800138000", payload.path("text").path("mentioned_mobile_list").get(0).asText());
        assertFalse(payload.has("markdown"));

        ArgumentCaptor<MsgSendLog> logCap = ArgumentCaptor.forClass(MsgSendLog.class);
        verify(sendLogService).saveOrUpdate(logCap.capture());
        assertEquals("SQL", logCap.getValue().getNotifyType());
        assertEquals("zhangsan,13800138000", logCap.getValue().getNotifyUsers());
    }

    @Test
    void sendMsgWithoutNotifyUsersShouldNotMentionAnyone() {
        stubAlwaysPushWindow();

        MsgForm form = MsgForm.builder(MsgType.ERROR, "SQL预警通知", "郑州生产");
        form.webhook("http://wh");
        service.sendMsg(form, sb -> sb.append("文件: a.sql"));

        ArgumentCaptor<WechatMessage> msgCap = ArgumentCaptor.forClass(WechatMessage.class);
        verify(restTemplate).postForEntity(eq("http://wh"), msgCap.capture(), eq(String.class));
        assertEquals(null, msgCap.getValue().getText().getMentionedList());
        assertEquals(null, msgCap.getValue().getText().getMentionedMobileList());

        ArgumentCaptor<MsgSendLog> logCap = ArgumentCaptor.forClass(MsgSendLog.class);
        verify(sendLogService).saveOrUpdate(logCap.capture());
        assertEquals("SQL", logCap.getValue().getNotifyType());
        assertEquals(null, logCap.getValue().getNotifyUsers());
    }

    @Test
    void sendSimpleMarkDownMsgByLogShouldMarkNotifyTypeLog() {
        when(systemConfigService.getLogWechatWebhook()).thenReturn("http://wh");
        stubAlwaysPushWindow();

        service.sendSimpleMarkDownMsgByLog("日志内容", "郑州生产");

        ArgumentCaptor<MsgSendLog> logCap = ArgumentCaptor.forClass(MsgSendLog.class);
        verify(sendLogService).saveOrUpdate(logCap.capture());
        assertEquals("LOG", logCap.getValue().getNotifyType());
        assertEquals("markdown", logCap.getValue().getMsgType());
        assertEquals(null, logCap.getValue().getNotifyUsers());

        ArgumentCaptor<WechatMessage> msgCap = ArgumentCaptor.forClass(WechatMessage.class);
        verify(restTemplate).postForEntity(eq("http://wh"), msgCap.capture(), eq(String.class));
        JsonNode payload = new ObjectMapper().valueToTree(msgCap.getValue());
        assertFalse(payload.has("text"));
        assertFalse(payload.path("markdown").has("mentioned_list"));
        assertFalse(payload.path("markdown").has("mentioned_mobile_list"));
    }

    @Test
    void sendMsgAndStoreShouldRestoreMentionedFromStoredLogOnResend() {
        when(systemConfigService.getQuietStartHour()).thenReturn(0, 24);
        when(systemConfigService.getQuietEndHour()).thenReturn(0);

        MsgForm form = MsgForm.builder(MsgType.ERROR, "SQL预警通知", "郑州生产")
                .webhook("http://wh").notifyUsers("zhangsan,13800138000");
        service.sendMsg(form, sb -> sb.append("a.sql"));
        verifyNoInteractions(restTemplate);
        ArgumentCaptor<MsgSendLog> logCap = ArgumentCaptor.forClass(MsgSendLog.class);
        verify(sendLogService).saveOrUpdate(logCap.capture());
        MsgSendLog log = logCap.getValue();
        assertFalse(log.getSendStatus());

        service.sendMsgAndStore("补推内容", log.getMsgType(), log.getSendWebhook(), log);

        ArgumentCaptor<WechatMessage> msgCap = ArgumentCaptor.forClass(WechatMessage.class);
        verify(restTemplate).postForEntity(eq("http://wh"), msgCap.capture(), eq(String.class));
        assertEquals(Arrays.asList("zhangsan"), msgCap.getValue().getText().getMentionedList());
        assertEquals(Arrays.asList("13800138000"), msgCap.getValue().getText().getMentionedMobileList());
        assertTrue(log.getSendStatus());
    }
}
