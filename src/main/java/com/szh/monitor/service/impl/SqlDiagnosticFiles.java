package com.szh.monitor.service.impl;

import com.szh.monitor.config.SQLConfig;
import com.szh.monitor.form.SqlDiagnosticReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Component
public class SqlDiagnosticFiles {
    private static final Logger logger = LoggerFactory.getLogger(SqlDiagnosticFiles.class);
    public static final int MAX_FILES = 10;
    private static final int MAX_FILE_BYTES = 1024 * 1024;
    private final SQLConfig config;

    public SqlDiagnosticFiles(SQLConfig config) {
        this.config = config;
    }

    public List<String> validateSelection(String source, Object selection) throws IOException {
        if (!(selection instanceof List)) {
            throw new IllegalArgumentException("排查脚本必须是文件名列表");
        }
        Set<String> files = new LinkedHashSet<>();
        for (Object item : (List<?>) selection) {
            if (!(item instanceof String) || source.equals(item)) {
                throw new IllegalArgumentException("请选择其他 SQL 文件作为排查脚本");
            }
            String name = (String) item;
            Path path = resolve(name);
            long size = Files.size(path);
            if (size == 0 || size > MAX_FILE_BYTES) {
                throw new IllegalArgumentException("排查脚本不能为空，且单个文件不能超过 1 MB：" + name);
            }
            files.add(name);
            if (files.size() > MAX_FILES) {
                throw new IllegalArgumentException("最多配置 " + MAX_FILES + " 份排查脚本");
            }
        }
        return new ArrayList<>(files);
    }

    public List<SqlDiagnosticReport.Script> snapshot(List<String> files) {
        if (files == null || files.isEmpty()) return Collections.emptyList();
        List<SqlDiagnosticReport.Script> scripts = new ArrayList<>();
        for (String name : new LinkedHashSet<>(files)) {
            try (InputStream in = Files.newInputStream(resolve(name), LinkOption.NOFOLLOW_LINKS)) {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (data.size() + count > MAX_FILE_BYTES) throw new IOException("文件过大");
                    data.write(buffer, 0, count);
                }
                if (data.size() == 0) throw new IOException("文件为空");
                String content = StandardCharsets.UTF_8.newDecoder()
                        .decode(ByteBuffer.wrap(data.toByteArray())).toString();
                scripts.add(new SqlDiagnosticReport.Script(name, content));
            } catch (IOException | IllegalArgumentException e) {
                logger.warn("排查脚本无法附带：{}（{}）", name, e.getClass().getSimpleName());
            }
        }
        return scripts;
    }

    private Path resolve(String name) throws IOException {
        if (name == null || !name.endsWith(".sql") || name.contains("/") || name.contains("\\")
                || name.contains(":") || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("排查脚本只能选择 SQL 文件维护中的文件");
        }
        String root = config.getSqlAbsoluteDir();
        Path directory = root != null && !root.isEmpty()
                ? Paths.get(root) : config.getSqlDir().getFile().toPath();
        Path file = directory.resolve(name);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("排查脚本不存在：" + name);
        }
        return file;
    }
}
