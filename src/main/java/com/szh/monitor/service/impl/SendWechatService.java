package com.szh.monitor.service.impl;

import com.szh.monitor.config.BaseConfig;
import com.szh.monitor.entity.MsgSendLog;
import com.szh.monitor.enums.MsgType;
import com.szh.monitor.form.MsgForm;
import com.szh.monitor.form.WechatMessage;
import com.szh.monitor.service.MsgSendLogService;
import com.szh.monitor.service.SendService;
import com.szh.monitor.service.SystemConfigService;
import com.szh.monitor.util.PushContactSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@Service
public class SendWechatService implements SendService {
    Logger logger = LoggerFactory.getLogger(SendWechatService.class);
    private final RestTemplate restTemplate;

    @Autowired
    private BaseConfig baseConfig;
    @Autowired
    private MsgSendLogService sendLogService;
    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private SqlDiagnosticReportService diagnosticReportService;

    public SendWechatService(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    private volatile LocalDate lastPushDate = null;


    @Override
    public void sendMsg(MsgForm msgForm, Consumer<StringBuilder> msg) {
        StringBuilder sendMessage = new StringBuilder();
        if(MsgType.ERROR.equals(msgForm.getMsgType())){
            sendMessage.append("⚠️");
        }else{
            sendMessage.append("✅");
        }
        sendMessage.append(msgForm.getEnvironmentName()).append("-").append(msgForm.getTitle()).append("\n");
        msg.accept(sendMessage);
        // 优先使用 MsgForm 中的 webhook，没有则用全局默认
        String webhook = msgForm.getWebhook() != null && !msgForm.getWebhook().isEmpty()
                ? msgForm.getWebhook()
                : systemConfigService.getWechatWebhook();
        if (webhook == null || webhook.isEmpty()) {
            webhook = baseConfig.getWechatWebhook();
        }
        String notifyUsers = msgForm.getNotifyUsers() == null || msgForm.getNotifyUsers().isEmpty()
                ? null : String.join(",", msgForm.getNotifyUsers());
        String content = appendDiagnosticLink(sendMessage.toString(), msgForm);
        sendNewMsgAndStore(content,"text",webhook,msgForm.getEnvironmentName(),"SQL",notifyUsers,
                PushContactSnapshot.capture(msgForm.getNotifyContacts()));
    }

    private String appendDiagnosticLink(String content, MsgForm message) {
        if (message.getDiagnosticFiles() == null || message.getDiagnosticFiles().isEmpty()) return content;
        String link = null;
        try {
            link = diagnosticReportService.publish(message.getEnvironmentName(), message.getDiagnosticFiles());
        } catch (RuntimeException e) {
            logger.warn("生成 SQL 排查链接失败，预警仍照常发送：{}", message.getEnvironmentName(), e);
        }
        String appendix = link == null ? "\n排查脚本暂不可用，请在 SQL 文件维护中检查配置。"
                : "\n排查脚本（打开网页可一键复制）：\n" + link;
        // 企微文本上限为 2048 字节，留出免打扰补推前缀的空间，避免截掉链接。
        int budget = 1900 - appendix.getBytes(StandardCharsets.UTF_8).length;
        if (content.getBytes(StandardCharsets.UTF_8).length > budget) {
            int end = 0;
            int bytes = 0;
            while (end < content.length()) {
                int point = content.codePointAt(end);
                int size = point <= 0x7f ? 1 : point <= 0x7ff ? 2 : point <= 0xffff ? 3 : 4;
                if (bytes + size > budget - 3) break;
                bytes += size;
                end += Character.charCount(point);
            }
            content = content.substring(0, end) + "...";
        }
        return content + appendix;
    }
    @Scheduled(fixedRate = 60_000)
    public void pushMsg(){
        // 从DB读取补推时间配置（默认 09:30）
        String pushTime = systemConfigService.getConfigValue("push_time");
        if (pushTime == null || pushTime.isEmpty()) {
            pushTime = "09:30";
        }
        String[] parts = pushTime.split(":");
        int targetHour = Integer.parseInt(parts[0]);
        int targetMinute = Integer.parseInt(parts[1]);
        LocalDateTime now = LocalDateTime.now();
        // 只在目标小时+分钟内执行一次（避免每分钟重复触发）
        if (now.getHour() != targetHour || now.getMinute() != targetMinute) {
            return;
        }
        // 一天只跑一次
        if (lastPushDate != null && lastPushDate.equals(now.toLocalDate())) {
            return;
        }
        lastPushDate = now.toLocalDate();

        int quietStart = systemConfigService.getQuietStartHour();
        int quietEnd = systemConfigService.getQuietEndHour();
        String notice = String.format("%02d点~%02d点 产生的异常消息补推\n", quietStart, quietEnd);
       List<MsgSendLog> msgSendLogs = sendLogService.findSendStatusFalse();
        for (MsgSendLog msgSendLog : msgSendLogs) {
            try {
                //5秒发一条
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            String appendContent = notice;
            if ("markdown".equals(msgSendLog.getMsgType())) {
                appendContent = "> "+appendContent;
            }
            String content = appendContent+msgSendLog.getContent();
            try {
                sendMsgAndStore(content,msgSendLog.getMsgType(),msgSendLog.getSendWebhook(),msgSendLog);
            } catch (Exception e) {
                logger.error("补推消息失败: id={}, webhook={}", msgSendLog.getId(), msgSendLog.getSendWebhook(), e);
            }
        }
    }

    private void sendNewMsgAndStore(String msg, String msgType, String webHook, String environmentName,
                                    String notifyType, String notifyUsers, String notifyContactSnapshot) {
        MsgSendLog msgSendLog = new MsgSendLog();
        msgSendLog.setCreateTime(LocalDateTime.now());
        msgSendLog.setMsgType(msgType);
        msgSendLog.setContent(msg);
        msgSendLog.setSendWebhook(webHook);
        msgSendLog.setEnvironmentName(environmentName);
        msgSendLog.setNotifyType(notifyType);
        msgSendLog.setNotifyUsers(notifyUsers);
        msgSendLog.setNotifyContactSnapshot(notifyContactSnapshot);
        sendMsgAndStore(msg, msgType, webHook, msgSendLog);
    }

    public void sendMsgAndStore(String msg, String msgType, String webHook, MsgSendLog msgSendLog) {
        int hour = LocalDateTime.now().getHour();
        int quietStart = systemConfigService.getQuietStartHour();
        int quietEnd = systemConfigService.getQuietEndHour();
        if (hour >= quietStart || hour < quietEnd) {
            // 20点-8点不推送短信
            logger.info("{}-{}点不推送预警 推送内容固化,择机推送", quietEnd, quietStart);
            msgSendLog.setSendStatus(false);
        }else{
            // 使用RestTemplate发送HTTP请求
            // 实际实现见定时任务类中的restTemplate
            WechatMessage wechatMessage = new WechatMessage();
            if ("text".equals(msgType)) {
                wechatMessage.setMsgtype("text");
                wechatMessage.setText(new WechatMessage.Text(msg));
                fillMentioned(wechatMessage.getText(), msgSendLog.getNotifyUsers());
            } else if ("markdown".equals(msgType)) {
                wechatMessage.setMsgtype("markdown");
                wechatMessage.setMarkdown(new WechatMessage.Text(msg));
            }
            restTemplate.postForEntity(
                    webHook,
                    wechatMessage,
                    String.class
            );
            msgSendLog.setSendDate(LocalDateTime.now());
            msgSendLog.setSendStatus(true);
        }
        sendLogService.saveOrUpdate(msgSendLog);
    }

    //把记录的通知人员分流到mentioned_list(userid)与mentioned_mobile_list(手机号)
    private void fillMentioned(WechatMessage.Text text, String notifyUsers) {
        if (notifyUsers == null || notifyUsers.trim().isEmpty()) return;
        List<String> userIds = new ArrayList<>();
        List<String> mobiles = new ArrayList<>();
        for (String u : notifyUsers.split(",")) {
            String t = u.trim();
            if (t.isEmpty() || "@all".equalsIgnoreCase(t)) continue;
            if (t.matches("\\d{11}")) {
                mobiles.add(t);
            } else {
                userIds.add(t);
            }
        }
        if (!userIds.isEmpty()) text.setMentionedList(userIds);
        if (!mobiles.isEmpty()) text.setMentionedMobileList(mobiles);
    }


    @Override
    public void sendSimpleMarkDownMsgByLog(String content, String environmentName) {
        String webhook = systemConfigService.getLogWechatWebhook();
        if (webhook == null || webhook.isEmpty()) {
            webhook = baseConfig.getLogWechatWebhook();
        }
        sendNewMsgAndStore(content,"markdown", webhook, environmentName, "LOG", null, null);
    }

    @Override
    public void sendSimpleMarkDownMsgByLog(String content, String environmentName, String webhook) {
        if (webhook == null || webhook.isEmpty()) {
            webhook = systemConfigService.getLogWechatWebhook();
            if (webhook == null || webhook.isEmpty()) {
                webhook = baseConfig.getLogWechatWebhook();
            }
        }
        sendNewMsgAndStore(content, "markdown", webhook, environmentName, "LOG", null, null);
    }


}
