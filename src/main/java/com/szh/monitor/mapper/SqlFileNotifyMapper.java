package com.szh.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.szh.monitor.entity.SqlFileNotify;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface SqlFileNotifyMapper extends BaseMapper<SqlFileNotify> {
    @Insert("INSERT INTO sql_file_notify (sql_file_name, notify_users, create_time, update_time) "
            + "VALUES (#{fileName}, #{users}, #{now}, #{now}) "
            + "ON CONFLICT(sql_file_name) DO UPDATE "
            + "SET notify_users = excluded.notify_users, update_time = excluded.update_time")
    int upsert(@Param("fileName") String fileName, @Param("users") String users,
               @Param("now") LocalDateTime now);
}
