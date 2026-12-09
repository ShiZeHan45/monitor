package com.szh.monitor.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.szh.monitor.config.SQLConfig;
import com.szh.monitor.context.ExecuteJDBCContext;
import com.szh.monitor.context.SpringContextUtil;
import com.szh.monitor.entity.SqlDataSource;
import com.szh.monitor.enums.MsgType;
import com.szh.monitor.exception.SQLExecutorFailException;
import com.szh.monitor.form.MsgForm;
import com.szh.monitor.service.ExecutorService;
import com.szh.monitor.service.SqlDataSourceService;
import com.szh.monitor.service.SqlExecuteLogService;
import com.szh.monitor.entity.SqlFileNotify;
import com.szh.monitor.service.SqlFileNotifyService;
import com.szh.monitor.util.NotifyUsers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.FileCopyUtils;
import org.springframework.util.StringUtils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

/**
 * SQL类型的检测
 */
@Service
public class SqlExecutorService implements ExecutorService {
    Logger logger = LoggerFactory.getLogger(SqlExecutorService.class);

    @Autowired
    private SqlExecuteLogService sqlExecuteLogService;

    @Autowired
    private ExecuteJDBCContext executeJDBCContext;

    @Autowired
    private SQLConfig SQLConfig;
    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SendDispatchService sendDispatchService;

    @Autowired
    private SqlDataSourceService sqlDataSourceService;

    @Autowired
    private SqlFileNotifyService sqlFileNotifyService;

    public void executeSqlFiles(String environmentName, String jdbcTemplateName, List<String> failSQLFiles) {
        File directory = null;
        try {
            //初始化SQL文件夹
            if (StringUtils.hasText(SQLConfig.getSqlAbsoluteDir())) {
                directory = new File(SQLConfig.getSqlAbsoluteDir());
            } else {
                directory = SQLConfig.getSqlDir().getFile();
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        if (!directory.exists() || !directory.isDirectory()) {
            throw new RuntimeException("SQL目录不存在");
        }
        List<String> executeSqlList = executeJDBCContext.getExecuteSqlList(environmentName);

        //拉取文件夹下的SQL文件
        File[] sqlFiles = directory.listFiles((dir, name) -> name.endsWith(".sql")&&executeSqlList.contains(name));
        if (sqlFiles == null) return;
        if (!CollectionUtils.isEmpty(failSQLFiles)) {
            sqlFiles = Arrays.stream(sqlFiles)
                    .filter(file -> failSQLFiles.contains(file.getName())).toArray(File[]::new);
        }

        //获取SQL连接
        JdbcTemplate jdbcTemplate = SpringContextUtil.getBean(jdbcTemplateName, JdbcTemplate.class);
        logger.info("当前环境：{} 开始执行SQL文件：{}", environmentName, Arrays.stream(sqlFiles).map(File::getName).collect(Collectors.joining(",")));

        // 获取数据源级webhook（为空则推送使用全局默认）
        SqlDataSource dataSource = sqlDataSourceService.getByEnvironmentName(environmentName);
        String webhook = dataSource != null ? dataSource.getWebhook() : null;

        //全局异常标识，只要其中一个文件执行出错，则标记为true
        boolean exception = false;
        //记录执行成功的SQL文件和执行失败的SQL文件
        List<String> successSQLFileName = new ArrayList<>();
        List<String> skipSQLFileName = new ArrayList<>();
        List<String> failSQLFileName = new ArrayList<>();
        //遍历从SQL文件夹获取的文件
        for (File sqlFile : sqlFiles) {
            if (!executeJDBCContext.executeAble(environmentName, sqlFile.getName())) {
                skipSQLFileName.add(sqlFile.getName());
                continue;
            }
            String sql = null;
            try {
                sql = new String(FileCopyUtils.copyToByteArray(sqlFile), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }

            try {
                List<Map<String, Object>> results = jdbcTemplate.queryForList(sql);
                if (!results.isEmpty()) {
                    logger.debug("文件：{} 查询结果：{}", sqlFile.getName(), objectMapper.writeValueAsString(results));
                    sendDispatchService.sendMsg(withNotifyConfiguration(
                            MsgForm.builder(MsgType.ERROR, getTitle(), environmentName).webhook(webhook),
                            Collections.singletonList(sqlFile.getName())), (StringBuilder appendMsg) -> {
                        appendMsg.append("文件: ").append(sqlFile.getName()).append("\n\n");

                        // 添加表头
                        if (!results.isEmpty()) {
                            Map<String, Object> firstRow = results.get(0);
                            appendMsg.append(String.join("\t", firstRow.keySet())).append("\n");
                        }

                        // 添加数据行
                        for (Map<String, Object> row : results) {
                            appendMsg.append(String.join("\t", row.values().stream()
                                    .map(o -> {
                                        if (o == null) {
                                            return "";
                                        }
                                        return o.toString();
                                    })
                                    .toArray(String[]::new))
                            ).append("\n");
                        }
                    });
                }
                successSQLFileName.add(sqlFile.getName());
                executeJDBCContext.executeFileCount(environmentName, sqlFile.getName());
                sqlExecuteLogService.saveOrUpdate(environmentName, sqlFile.getName());
            } catch (Exception e) {
                //无上限次数的SQL文件不计失败次数
                if (CollectionUtils.isEmpty(SQLConfig.getUnLimitCheckFiles()) ||
                        SQLConfig.getUnLimitCheckFiles().stream().noneMatch(x -> x.equals(sqlFile.getName()))) {
                    failSQLFileName.add(sqlFile.getName());
                    logger.error("执行SQL文件【{}】出错,跳过，执行下一个文件", sqlFile.getName(), e);
                    exception = true;
                }
            }
        }
        logger.info("执行成功的SQL文件 {}", successSQLFileName);
        logger.info("不满足执行条件，跳过的SQL文件 {}", skipSQLFileName);
        if (exception) {
            logger.info("执行失败的SQL文件 {}", failSQLFileName);
            throw new SQLExecutorFailException(MessageFormat.format("环境{0}执行SQL出现异常", environmentName), failSQLFileName);
        }

    }

    public void execute(BiConsumer<String, String> consumer) {
        executeJDBCContext.getJBDCTemplate().forEach((environmentName, jdbcTemplateName) -> {
            //检查数据源是否在线
            SqlDataSource dataSource = sqlDataSourceService.getByEnvironmentName(environmentName);
            if (dataSource == null || dataSource.getIsOnline() == null || dataSource.getIsOnline() == 0) {
                logger.debug("数据源 [{}] 离线，跳过SQL执行", environmentName);
                return;
            }

            // 检查是否在配置的执行星期内
            int dayOfWeek = LocalDate.now().getDayOfWeek().getValue();
            if (dataSource.getWeek() != null && !dataSource.getWeek().isEmpty()) {
                try {
                    List<Integer> week = objectMapper.readValue(dataSource.getWeek(), new com.fasterxml.jackson.core.type.TypeReference<List<Integer>>() {});
                    if (!week.contains(dayOfWeek)) {
                        logger.debug("数据源 [{}] 不在配置的执行星期内，跳过SQL执行", environmentName);
                        return;
                    }
                } catch (Exception e) {
                    logger.warn("解析数据源 [{}] 的星期配置失败", environmentName);
                }
            }

            // 检查是否在配置的执行时间段内
            LocalTime now = LocalTime.now();
            if (dataSource.getStartTime() != null && !dataSource.getStartTime().isEmpty()
                    && dataSource.getEndTime() != null && !dataSource.getEndTime().isEmpty()) {
                try {
                    LocalTime start = LocalTime.parse(dataSource.getStartTime());
                    LocalTime end = LocalTime.parse(dataSource.getEndTime());
                    if (now.isBefore(start) || now.isAfter(end)) {
                        logger.debug("数据源 [{}] 不在配置的执行时间段内，跳过SQL执行", environmentName);
                        return;
                    }
                } catch (Exception e) {
                    logger.warn("解析数据源 [{}] 的时间段配置失败", environmentName);
                }
            }

            // 获取数据源级webhook（可能为空，为空时推送使用全局webhook）
            String webhook = dataSource.getWebhook();

            try {
                consumer.accept(environmentName, jdbcTemplateName);
                //执行到此处，肯定是全部成功执行，那么会将所有文件的失败计数归零
                executeJDBCContext.clearFailedCount(environmentName);
            } catch (SQLExecutorFailException e) {
                //错误计数
                int failedCount = executeJDBCContext.addFailedCount(environmentName, e.getFailSQLFiles());
                if (failedCount > 0 && failedCount % 8 == 0) {
                    sendExecutionFailure(environmentName, webhook, failedCount, e.getFailSQLFiles());
                }
                logger.error(MessageFormat.format("当前环境：{0} SQL任务执行失败 累计失败次数{1}", environmentName, failedCount), e);
            } catch (Exception e) {
                logger.error("数据脚本执行不可预见异常 请检查环境 ", e);
                sendDispatchService.sendMsg(MsgForm.builder(MsgType.ERROR, "数据脚本执行不可预见异常", environmentName).webhook(webhook), (StringBuilder appendMsg) -> {
                    appendMsg.append("数据脚本执行不可预见异常 请检查环境");
                });
            }
        });
    }


    @Override
    public void execute() {
        execute((environmentName, jdbcTemplateName) -> {
            executeSqlFiles(environmentName, jdbcTemplateName, null);
        });
    }

    @Override
    public void executeSingle(String environmentName) {
        String jdbcTemplateName = executeJDBCContext.getJBDCTemplate().get(environmentName);
        if (jdbcTemplateName == null) {
            logger.debug("环境 [{}] 无JdbcTemplate，跳过", environmentName);
            return;
        }
        SqlDataSource dataSource = sqlDataSourceService.getByEnvironmentName(environmentName);
        if (dataSource == null || dataSource.getIsOnline() == null || dataSource.getIsOnline() == 0) {
            logger.debug("数据源 [{}] 离线，跳过SQL执行", environmentName);
            return;
        }

        // 检查是否在配置的执行星期内
        int dayOfWeek = LocalDate.now().getDayOfWeek().getValue();
        if (dataSource.getWeek() != null && !dataSource.getWeek().isEmpty()) {
            try {
                List<Integer> week = objectMapper.readValue(dataSource.getWeek(), new com.fasterxml.jackson.core.type.TypeReference<List<Integer>>() {});
                if (!week.contains(dayOfWeek)) {
                    logger.debug("数据源 [{}] 不在配置的执行星期内，跳过SQL执行", environmentName);
                    return;
                }
            } catch (Exception e) {
                logger.warn("解析数据源 [{}] 的星期配置失败", environmentName);
            }
        }

        // 检查是否在配置的执行时间段内
        LocalTime now = LocalTime.now();
        if (dataSource.getStartTime() != null && !dataSource.getStartTime().isEmpty()
                && dataSource.getEndTime() != null && !dataSource.getEndTime().isEmpty()) {
            try {
                LocalTime start = LocalTime.parse(dataSource.getStartTime());
                LocalTime end = LocalTime.parse(dataSource.getEndTime());
                if (now.isBefore(start) || now.isAfter(end)) {
                    logger.debug("数据源 [{}] 不在配置的执行时间段内，跳过SQL执行", environmentName);
                    return;
                }
            } catch (Exception e) {
                logger.warn("解析数据源 [{}] 的时间段配置失败", environmentName);
            }
        }

        try {
            executeSqlFiles(environmentName, jdbcTemplateName, null);
            executeJDBCContext.clearFailedCount(environmentName);
        } catch (SQLExecutorFailException e) {
            int failedCount = executeJDBCContext.addFailedCount(environmentName, e.getFailSQLFiles());
            if (failedCount > 0 && failedCount % 8 == 0) {
                sendExecutionFailure(environmentName, dataSource.getWebhook(), failedCount, e.getFailSQLFiles());
            }
            logger.error(MessageFormat.format("当前环境：{0} SQL任务执行失败 累计失败次数{1}", environmentName, failedCount), e);
        } catch (Exception e) {
            logger.error("数据脚本执行不可预见异常 请检查环境 ", e);
            sendDispatchService.sendMsg(MsgForm.builder(MsgType.ERROR, "数据脚本执行不可预见异常", environmentName).webhook(dataSource.getWebhook()), (StringBuilder appendMsg) -> {
                appendMsg.append("数据脚本执行不可预见异常 请检查环境");
            });
        }
    }

    private void sendExecutionFailure(String environmentName, String webhook, int failedCount, List<String> fileNames) {
        sendDispatchService.sendMsg(withNotifyConfiguration(
                MsgForm.builder(MsgType.ERROR, "数据脚本执行异常", environmentName).webhook(webhook), fileNames), content -> {
            content.append("失败文件：").append(String.join("、", fileNames)).append('\n');
            content.append("累计失败 ").append(failedCount).append(" 次，具体原因请查看 SQL 执行日志。");
        });
    }

    private MsgForm withNotifyConfiguration(MsgForm message, List<String> fileNames) {
        LinkedHashSet<String> users = new LinkedHashSet<>();
        LinkedHashSet<String> scripts = new LinkedHashSet<>();
        for (String fileName : new LinkedHashSet<>(fileNames)) {
            SqlFileNotify config = sqlFileNotifyService.getByFileName(fileName);
            if (config == null) continue;
            users.addAll(NotifyUsers.parse(config.getNotifyUsers()));
            if (config.getDiagnosticFiles() != null) scripts.addAll(config.getDiagnosticFiles());
        }
        return message.notifyUsers(new ArrayList<>(users)).diagnosticFiles(new ArrayList<>(scripts));
    }

    @Override
    public void executeRetry() {
        execute((environmentName, jdbcTemplateName) -> {
            List<String> failFiles = executeJDBCContext.getFailFiles(environmentName);
            if (CollectionUtils.isEmpty(failFiles)) {
                return;
            }
            logger.info("{}环境，开始重试执行失败的SQL文件{}", environmentName, failFiles);
            executeSqlFiles(environmentName, jdbcTemplateName, failFiles);
        });
    }

    @Override
    public String getTitle() {
        return "SQL预警通知";
    }

    public static void main(String[] args) {
        System.out.println(16 % 8);
    }
}
