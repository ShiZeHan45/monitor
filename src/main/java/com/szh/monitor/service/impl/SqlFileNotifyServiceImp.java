package com.szh.monitor.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.szh.monitor.entity.SqlFileNotify;
import com.szh.monitor.mapper.SqlFileNotifyMapper;
import com.szh.monitor.service.SqlFileNotifyService;
import com.szh.monitor.util.NotifyUsers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class SqlFileNotifyServiceImp implements SqlFileNotifyService {

    @Autowired
    private SqlFileNotifyMapper sqlFileNotifyMapper;

    @Override
    public SqlFileNotify getByFileName(String sqlFileName) {
        return sqlFileNotifyMapper.selectOne(new LambdaQueryWrapper<SqlFileNotify>()
                .eq(SqlFileNotify::getSqlFileName, sqlFileName));
    }

    @Override
    public List<SqlFileNotify> listAll() {
        return sqlFileNotifyMapper.selectList(
                new LambdaQueryWrapper<SqlFileNotify>().orderByAsc(SqlFileNotify::getSqlFileName));
    }

    @Override
    public void saveNotify(String sqlFileName, String notifyUsers) {
        List<String> users = NotifyUsers.parse(notifyUsers);
        if (users.stream().anyMatch(user -> user.startsWith("@"))) {
            throw new IllegalArgumentException("请输入具体成员账号或手机号，无需输入 @，不支持 @所有人");
        }
        if (users.isEmpty()) {
            sqlFileNotifyMapper.delete(new LambdaQueryWrapper<SqlFileNotify>()
                    .eq(SqlFileNotify::getSqlFileName, sqlFileName));
        } else {
            sqlFileNotifyMapper.upsert(sqlFileName, String.join(",", users), LocalDateTime.now());
        }
    }
}
