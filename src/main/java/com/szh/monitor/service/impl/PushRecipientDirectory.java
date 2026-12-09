package com.szh.monitor.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.szh.monitor.entity.PushRecipient;
import com.szh.monitor.entity.SqlFileNotify;
import com.szh.monitor.form.MsgForm;
import com.szh.monitor.mapper.MsgSendLogMapper;
import com.szh.monitor.mapper.PushRecipientMapper;
import com.szh.monitor.mapper.SqlFileNotifyMapper;
import com.szh.monitor.util.NotifyUsers;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class PushRecipientDirectory {
    private final PushRecipientMapper recipients;
    private final SqlFileNotifyMapper configs;
    private final MsgSendLogMapper logs;

    public PushRecipientDirectory(PushRecipientMapper recipients, SqlFileNotifyMapper configs, MsgSendLogMapper logs) {
        this.recipients = recipients;
        this.configs = configs;
        this.logs = logs;
    }

    public List<PushRecipient> list() {
        return recipients.selectList(new LambdaQueryWrapper<PushRecipient>()
                .orderByAsc(PushRecipient::getName, PushRecipient::getId));
    }

    @Transactional("primaryTransactionManager")
    public PushRecipient create(String name, String mobile) {
        PushRecipient recipient = validated(name, mobile);
        rejectDuplicate(recipient);
        try {
            recipients.insert(recipient);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("该手机号已在人员目录中");
        }
        linkLegacy(recipient);
        return recipient;
    }

    @Transactional("primaryTransactionManager")
    public PushRecipient update(long id, String name, String mobile) {
        PushRecipient previous = recipients.selectById(id);
        if (previous == null) return null;
        PushRecipient recipient = validated(name, mobile);
        recipient.setId(id);
        rejectDuplicate(recipient);
        linkLegacy(previous);
        try {
            recipients.updateById(recipient);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("该手机号已在人员目录中");
        }
        linkLegacy(recipient);
        return recipient;
    }

    @Transactional("primaryTransactionManager")
    public boolean delete(long id) {
        if (recipients.deleteIfUnused(id) == 1) return true;
        if (recipients.selectById(id) == null) return false;
        throw new IllegalStateException("该人员仍被 SQL 文件引用，请先取消选择");
    }

    public void validateIds(List<Long> ids) {
        if (!ids.isEmpty() && recipients.selectBatchIds(ids).size() != ids.size()) {
            throw new IllegalArgumentException("选中的人员已不存在，请刷新后重新选择");
        }
    }

    public MsgForm resolve(MsgForm message, Collection<SqlFileNotify> configuration) {
        Set<String> legacy = new LinkedHashSet<>();
        Set<String> ids = new LinkedHashSet<>();
        Set<String> scripts = new LinkedHashSet<>();
        for (SqlFileNotify cfg : configuration) {
            legacy.addAll(NotifyUsers.parse(cfg.getNotifyUsers()));
            ids.addAll(NotifyUsers.parse(cfg.getRecipientIds()));
            if (cfg.getDiagnosticFiles() != null) scripts.addAll(cfg.getDiagnosticFiles());
        }
        Map<String, PushRecipient> snapshot = new LinkedHashMap<>();
        if (!ids.isEmpty() || legacy.stream().anyMatch(value -> value.matches("\\d{11}"))) {
            Map<String, PushRecipient> byId = new HashMap<>();
            Map<String, PushRecipient> byMobile = new HashMap<>();
            for (PushRecipient person : list()) {
                byId.put(String.valueOf(person.getId()), person);
                byMobile.put(person.getMobile(), person);
            }
            for (String id : ids) {
                PushRecipient person = byId.get(id);
                if (person != null) snapshot.putIfAbsent(person.getMobile(), person);
            }
            for (String address : legacy) {
                PushRecipient person = byMobile.get(address);
                if (person != null) snapshot.putIfAbsent(address, person);
            }
        }
        Set<String> destinations = new LinkedHashSet<>(snapshot.keySet());
        destinations.addAll(legacy);
        message.setNotifyContacts(snapshot);
        return message.notifyUsers(new ArrayList<>(destinations)).diagnosticFiles(new ArrayList<>(scripts));
    }

    private void rejectDuplicate(PushRecipient recipient) {
        PushRecipient other = recipients.selectOne(new LambdaQueryWrapper<PushRecipient>()
                .eq(PushRecipient::getMobile, recipient.getMobile()));
        if (other != null && !other.getId().equals(recipient.getId())) {
            throw new IllegalArgumentException("该手机号已在人员目录中");
        }
    }

    private void linkLegacy(PushRecipient person) {
        String mobile = person.getMobile();
        String token = "," + mobile + ",";
        for (SqlFileNotify config : configs.selectList(new LambdaQueryWrapper<SqlFileNotify>()
                .apply("instr(',' || notify_users || ',', {0}) > 0", token))) {
            List<String> users = NotifyUsers.parse(config.getNotifyUsers());
            users.remove(mobile);
            Set<String> ids = new LinkedHashSet<>(NotifyUsers.parse(config.getRecipientIds()));
            ids.add(person.getId().toString());
            configs.update(null, new LambdaUpdateWrapper<SqlFileNotify>()
                    .eq(SqlFileNotify::getId, config.getId())
                    .set(SqlFileNotify::getNotifyUsers, users.isEmpty() ? null : String.join(",", users))
                    .set(SqlFileNotify::getRecipientIds, String.join(",", ids)));
        }
        logs.linkLegacyRecipient(token, "$.\"" + mobile + "\"", person.getId(), person.getName());
    }

    private PushRecipient validated(String name, String mobile) {
        String label = name == null ? "" : name.trim();
        String number = mobile == null ? "" : mobile.trim();
        if (label.isEmpty() || label.length() > 50 || label.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("请输入 1–50 字的人员名称");
        }
        if (!number.matches("1[0-9]{10}")) throw new IllegalArgumentException("请输入 11 位手机号");
        PushRecipient person = new PushRecipient();
        person.setName(label);
        person.setMobile(number);
        return person;
    }
}
