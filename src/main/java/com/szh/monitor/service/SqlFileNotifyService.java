package com.szh.monitor.service;

import com.szh.monitor.entity.SqlFileNotify;

import java.util.List;

public interface SqlFileNotifyService {
    //按SQL文件名查询通知人员配置
    SqlFileNotify getByFileName(String sqlFileName);

    //查询全部配置
    List<SqlFileNotify> listAll();

    // 兼容旧客户端：仅更新人员，不改已配置的排查脚本。
    void saveNotify(String sqlFileName, String notifyUsers);

    void saveNotify(String sqlFileName, String notifyUsers, List<String> diagnosticFiles);

    void saveSelection(String sqlFileName, String legacyUsers, List<Long> recipientIds, List<String> diagnosticFiles);
}
