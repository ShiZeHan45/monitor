package com.szh.monitor.form;

import com.szh.monitor.enums.MsgType;
import com.szh.monitor.entity.PushRecipient;
import com.szh.monitor.util.NotifyUsers;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class MsgForm {
    //消息类型
    private MsgType msgType;
    //标题
    private String title;
    //环境信息
    private String environmentName;
    //webhook，为空则使用全局默认
    private String webhook;
    //@的通知人员（企业微信userid或手机号）
    private List<String> notifyUsers;
    private Map<String, PushRecipient> notifyContacts;
    private List<String> diagnosticFiles;

    public MsgForm(MsgType msgType,String title,String environmentName){
        this.msgType = msgType;
        this.title = title;
        this.environmentName = environmentName;
    }

    public static MsgForm builder(MsgType msgType,String title,String environmentName){
        return new MsgForm(msgType,title,environmentName);
    }

    public MsgForm webhook(String webhook) {
        this.webhook = webhook;
        return this;
    }

    //通知人员支持逗号/空格/换行分隔的字符串，或直接传列表
    public MsgForm notifyUsers(String users) {
        return notifyUsers(NotifyUsers.parse(users));
    }

    public MsgForm notifyUsers(List<String> users) {
        this.notifyUsers = users;
        return this;
    }

    public MsgForm diagnosticFiles(List<String> files) {
        this.diagnosticFiles = files;
        return this;
    }
}
