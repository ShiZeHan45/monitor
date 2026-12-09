package com.szh.monitor.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.szh.monitor.config.SQLConfig;
import com.szh.monitor.entity.SqlExecuteRule;
import com.szh.monitor.entity.SqlFileNotify;
import com.szh.monitor.entity.SqlFileRole;
import com.szh.monitor.form.SqlFileEditor;
import com.szh.monitor.mapper.SqlExecuteRuleMapper;
import com.szh.monitor.mapper.SqlFileRoleMapper;
import com.szh.monitor.service.SqlFileNotifyService;
import lombok.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class SqlFileMaintenance {
    private static final Logger logger = LoggerFactory.getLogger(SqlFileMaintenance.class);
    private enum Role { CHECK, DIAGNOSTIC }
    private final SQLConfig sqlConfig;
    private final SqlExecuteRuleMapper rules;
    private final SqlFileRoleMapper roles;
    private final SqlFileNotifyService notifications;
    private final SqlDiagnosticFiles diagnosticFiles;
    private final TransactionTemplate transaction;

    public SqlFileMaintenance(SQLConfig sqlConfig, SqlExecuteRuleMapper rules, SqlFileRoleMapper roles,
                              SqlFileNotifyService notifications, SqlDiagnosticFiles diagnosticFiles,
                              @Qualifier("primaryTransactionManager") PlatformTransactionManager manager) {
        this.sqlConfig = sqlConfig;
        this.rules = rules;
        this.roles = roles;
        this.notifications = notifications;
        this.diagnosticFiles = diagnosticFiles;
        this.transaction = new TransactionTemplate(manager);
    }

    public List<Entry> catalog() throws IOException {
        Path directory = directory();
        if (!Files.isDirectory(directory)) return Collections.emptyList();
        Set<String> scheduled = rules.selectList(new LambdaQueryWrapper<SqlExecuteRule>()
                        .select(SqlExecuteRule::getSqlFileName)).stream()
                .map(SqlExecuteRule::getSqlFileName).collect(Collectors.toSet());
        Map<String, String> explicit = roles.selectList(null).stream()
                .collect(Collectors.toMap(SqlFileRole::getFileName, SqlFileRole::getRole));
        Set<String> checkWithNotifications = new HashSet<>();
        Set<String> linkedDiagnostics = new HashSet<>();
        for (SqlFileNotify notify : notifications.listAll()) {
            if (notify.getNotifyUsers() != null || notify.getRecipientIds() != null
                    || (notify.getDiagnosticFiles() != null && !notify.getDiagnosticFiles().isEmpty())) {
                checkWithNotifications.add(notify.getSqlFileName());
            }
            if (notify.getDiagnosticFiles() != null) linkedDiagnostics.addAll(notify.getDiagnosticFiles());
        }
        try (Stream<Path> items = Files.list(directory)) {
            return items.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".sql")).sorted()
                    .map(name -> {
                        boolean hasRule = scheduled.contains(name);
                        String role = hasRule ? Role.CHECK.name() : explicit.getOrDefault(name,
                                linkedDiagnostics.contains(name) && !checkWithNotifications.contains(name)
                                        ? Role.DIAGNOSTIC.name() : Role.CHECK.name());
                        return new Entry(name, role, hasRule);
                    }).collect(Collectors.toList());
        }
    }

    public synchronized void upload(String filename, String requestedRole, InputStream data) throws IOException {
        Path file = resolve(filename);
        Role role = parseRole(requestedRole == null ? Role.CHECK.name() : requestedRole);
        Files.createDirectories(file.getParent());
        if (role == Role.DIAGNOSTIC && hasRule(filename)) {
            throw new IllegalArgumentException("已有执行规则的文件不能上传为排查脚本");
        }
        Files.copy(data, file);
        try {
            transaction.executeWithoutResult(status -> {
                if (role == Role.DIAGNOSTIC) clearNotification(filename);
                roles.store(filename, role.name());
            });
        } catch (RuntimeException e) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException failure) {
                e.addSuppressed(failure);
            }
            throw e;
        }
    }

    public synchronized void edit(String filename, SqlFileEditor edit) throws IOException {
        Path file = resolve(filename);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new NoSuchFileException(filename);
        Role role = parseRole(edit.getRole());
        if (edit.getContent() == null || edit.getContent().trim().isEmpty()) {
            throw new IllegalArgumentException("SQL 内容不能为空");
        }
        byte[] before = Files.readAllBytes(file);
        byte[] after = edit.getContent().getBytes(StandardCharsets.UTF_8);
        Path staged = null;
        Path backup = null;
        boolean[] replaced = {false};
        try {
            if (!Arrays.equals(before, after)) {
                backup = Files.createTempFile(file.getParent(), ".sql-edit-", ".backup");
                Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                staged = Files.createTempFile(file.getParent(), ".sql-edit-", ".new");
                Files.copy(backup, staged, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                Files.write(staged, after);
            }
            final Path prepared = staged;
            transaction.executeWithoutResult(status -> {
                try {
                    saveSettings(filename, role, edit);
                    if (prepared != null) {
                        Files.move(prepared, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                        replaced[0] = true;
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (RuntimeException e) {
            if (replaced[0]) {
                try {
                    Files.move(backup, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException restoreError) {
                    logger.error("SQL 编辑回退失败，保留备份：{}", backup, restoreError);
                    e.addSuppressed(restoreError);
                    backup = null;
                }
            }
            if (e instanceof UncheckedIOException) throw ((UncheckedIOException) e).getCause();
            throw e;
        } finally {
            removeTemporary(staged);
            removeTemporary(backup);
        }
    }

    private void saveSettings(String filename, Role role, SqlFileEditor edit) throws IOException {
        SqlFileNotify previous = notifications.getByFileName(filename);
        Set<String> oldLinks = previous == null || previous.getDiagnosticFiles() == null
                ? Collections.emptySet() : new HashSet<>(previous.getDiagnosticFiles());
        if (role == Role.DIAGNOSTIC) {
            if (hasRule(filename)) throw new IllegalArgumentException("文件已有 SQL 执行规则，不能改为排查脚本");
            validateAndPreserveLinks(oldLinks, Collections.emptySet());
            clearNotification(filename);
        } else {
            if (edit.getNotifyUsers() == null || edit.getRecipientIds() == null || edit.getRecipientIds().size() > 100
                    || edit.getRecipientIds().stream().anyMatch(id -> id == null || id <= 0)) {
                throw new IllegalArgumentException("通知人员配置无效");
            }
            List<String> selected = diagnosticFiles.validateSelection(filename, edit.getDiagnosticFiles());
            validateAndPreserveLinks(oldLinks, new HashSet<>(selected));
            notifications.saveSelection(filename, edit.getNotifyUsers(),
                    new ArrayList<>(new LinkedHashSet<>(edit.getRecipientIds())), selected);
        }
        roles.store(filename, role.name());
    }

    private void validateAndPreserveLinks(Set<String> previous, Set<String> selected) throws IOException {
        if (previous.equals(selected)) return;
        Set<String> eligible = catalog().stream().filter(entry -> Role.DIAGNOSTIC.name().equals(entry.getRole()))
                .map(Entry::getFileName).collect(Collectors.toSet());
        if (selected.stream().anyMatch(name -> !eligible.contains(name) && !previous.contains(name))) {
            throw new IllegalArgumentException("请先将新关联的文件分类为排查脚本");
        }
        // 旧排查脚本若仅靠关联关系推断类别，取消最后一个关联后也要留在排查分区。
        for (String removed : previous) {
            if (!selected.contains(removed) && eligible.contains(removed)) {
                roles.store(removed, Role.DIAGNOSTIC.name());
            }
        }
    }

    private boolean hasRule(String filename) {
        return rules.selectCount(new LambdaQueryWrapper<SqlExecuteRule>()
                .eq(SqlExecuteRule::getSqlFileName, filename)) > 0;
    }

    private void clearNotification(String filename) {
        notifications.saveSelection(filename, "", Collections.emptyList(), Collections.emptyList());
    }

    private Role parseRole(String role) {
        if (Role.CHECK.name().equals(role)) return Role.CHECK;
        if (Role.DIAGNOSTIC.name().equals(role)) return Role.DIAGNOSTIC;
        throw new IllegalArgumentException("请选择脚本类别");
    }

    private Path directory() throws IOException {
        String path = sqlConfig.getSqlAbsoluteDir();
        return path == null || path.isEmpty() ? sqlConfig.getSqlDir().getFile().toPath() : Paths.get(path);
    }

    private Path resolve(String filename) throws IOException {
        if (filename == null || !filename.endsWith(".sql") || filename.contains("/") || filename.contains("\\")
                || filename.contains(":") || filename.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("请选择有效的 SQL 文件");
        }
        return directory().resolve(filename);
    }

    private void removeTemporary(Path file) {
        if (file == null) return;
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            logger.warn("清理 SQL 编辑临时文件失败：{}", file, e);
        }
    }

    @Value
    public static class Entry {
        String fileName;
        String role;
        boolean scheduled;
    }
}
