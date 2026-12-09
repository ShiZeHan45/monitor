package com.szh.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.szh.monitor.entity.SqlFileNotify;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface SqlFileNotifyMapper extends BaseMapper<SqlFileNotify> {
    @Insert("INSERT INTO sql_file_notify (sql_file_name, notify_users, create_time, update_time) "
            + "VALUES (#{fileName}, #{users}, #{now}, #{now}) "
            + "ON CONFLICT(sql_file_name) DO UPDATE "
            + "SET notify_users = excluded.notify_users, update_time = excluded.update_time")
    int upsert(@Param("fileName") String fileName, @Param("users") String users,
               @Param("now") LocalDateTime now);

    @Insert("INSERT INTO sql_file_notify (sql_file_name, notify_users, diagnostic_files, create_time, update_time) "
            + "VALUES (#{fileName}, #{users}, "
            + "#{files,jdbcType=VARCHAR,typeHandler=com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler}, #{now}, #{now}) "
            + "ON CONFLICT(sql_file_name) DO UPDATE SET notify_users = excluded.notify_users, "
            + "diagnostic_files = excluded.diagnostic_files, update_time = excluded.update_time")
    int upsertWithFiles(@Param("fileName") String fileName, @Param("users") String users,
                        @Param("files") List<String> files, @Param("now") LocalDateTime now);

    @Insert("INSERT INTO sql_file_notify (sql_file_name, notify_users, recipient_ids, diagnostic_files, create_time, update_time) "
            + "VALUES (#{fileName}, #{users}, #{recipientIds}, "
            + "#{files,jdbcType=VARCHAR,typeHandler=com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler}, #{now}, #{now}) "
            + "ON CONFLICT(sql_file_name) DO UPDATE SET notify_users = excluded.notify_users, "
            + "recipient_ids = excluded.recipient_ids, diagnostic_files = excluded.diagnostic_files, update_time = excluded.update_time")
    int upsertSelection(@Param("fileName") String fileName, @Param("users") String users,
                        @Param("recipientIds") String recipientIds, @Param("files") List<String> files,
                        @Param("now") LocalDateTime now);
}
