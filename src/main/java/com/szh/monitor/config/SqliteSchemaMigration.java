package com.szh.monitor.config;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * SQLite 老库增量列迁移：schema.sql 只建新表，已有表的缺失列在此补齐
 */
final class SqliteSchemaMigration {
    private SqliteSchemaMigration() {
    }

    static void migrate(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            addColumnIfMissing(statement, "msg_send_log", "notify_type");
            addColumnIfMissing(statement, "msg_send_log", "notify_users");
            addColumnIfMissing(statement, "msg_send_log", "notify_contact_snapshot");
            addColumnIfMissing(statement, "sql_file_notify", "diagnostic_files");
            addColumnIfMissing(statement, "sql_file_notify", "recipient_ids");
            // 历史记录按原有消息格式分类，不用当前的人员配置回填。
            statement.executeUpdate("UPDATE msg_send_log SET notify_type = "
                    + "CASE msg_type WHEN 'text' THEN 'SQL' WHEN 'markdown' THEN 'LOG' END "
                    + "WHERE (notify_type IS NULL OR trim(notify_type) = '') "
                    + "AND msg_type IN ('text', 'markdown')");
        }
    }

    private static void addColumnIfMissing(Statement statement, String table, String column) throws SQLException {
        try (ResultSet columns = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (columns.next()) {
                if (column.equalsIgnoreCase(columns.getString("name"))) return;
            }
        }
        statement.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " TEXT");
    }
}
