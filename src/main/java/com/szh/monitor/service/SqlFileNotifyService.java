package com.szh.monitor.service;

import com.szh.monitor.entity.SqlFileNotify;

import java.util.List;

public interface SqlFileNotifyService {
    //按SQL文件名查询通知人员配置
    SqlFileNotify getByFileName(String sqlFileName);

    //查询全部配置
    List<SqlFileNotify> listAll();

    //保存配置（notifyUsers为空则删除该文件配置）
    void saveNotify(String sqlFileName, String notifyUsers);
}
