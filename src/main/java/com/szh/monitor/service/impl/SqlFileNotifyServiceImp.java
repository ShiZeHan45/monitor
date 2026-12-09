package com.szh.monitor.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.szh.monitor.entity.SqlFileNotify;
import com.szh.monitor.mapper.SqlFileNotifyMapper;
import com.szh.monitor.service.SqlFileNotifyService;
import com.szh.monitor.util.NotifyUsers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class SqlFileNotifyServiceImp implements SqlFileNotifyService {

    @Autowired
    private SqlFileNotifyMapper sqlFileNotifyMapper;

    @Autowired
    private PushRecipientDirectory directory;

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
    @Transactional("primaryTransactionManager")
    public void saveNotify(String sqlFileName, String notifyUsers) {
        String users = normalizeUsers(notifyUsers);
        sqlFileNotifyMapper.upsert(sqlFileName, users, LocalDateTime.now());
        if (users == null) deleteIfEmpty(sqlFileName);
    }

    @Override
    @Transactional("primaryTransactionManager")
    public void saveNotify(String sqlFileName, String notifyUsers, List<String> diagnosticFiles) {
        String users = normalizeUsers(notifyUsers);
        sqlFileNotifyMapper.upsertWithFiles(sqlFileName, users,
                diagnosticFiles.isEmpty() ? null : diagnosticFiles, LocalDateTime.now());
        if (users == null && diagnosticFiles.isEmpty()) deleteIfEmpty(sqlFileName);
    }

    @Override
    @Transactional("primaryTransactionManager")
    public void saveSelection(String sqlFileName, String legacyUsers, List<Long> recipientIds, List<String> diagnosticFiles) {
        directory.validateIds(recipientIds);
        String users = normalizeUsers(legacyUsers);
        String ids = recipientIds.isEmpty() ? null
                : recipientIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        sqlFileNotifyMapper.upsertSelection(sqlFileName, users, ids,
                diagnosticFiles.isEmpty() ? null : diagnosticFiles, LocalDateTime.now());
        if (users == null && ids == null && diagnosticFiles.isEmpty()) deleteIfEmpty(sqlFileName);
    }

    private String normalizeUsers(String notifyUsers) {
        List<String> users = NotifyUsers.parse(notifyUsers);
        if (users.stream().anyMatch(user -> user.startsWith("@"))) {
            throw new IllegalArgumentException("请输入具体成员账号或手机号，无需输入 @，不支持 @所有人");
        }
        return users.isEmpty() ? null : String.join(",", users);
    }

    private void deleteIfEmpty(String name) {
        sqlFileNotifyMapper.delete(new LambdaQueryWrapper<SqlFileNotify>()
                .eq(SqlFileNotify::getSqlFileName, name)
                .isNull(SqlFileNotify::getNotifyUsers)
                .isNull(SqlFileNotify::getRecipientIds)
                .isNull(SqlFileNotify::getDiagnosticFiles));
    }
}
