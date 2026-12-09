package com.szh.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.szh.monitor.entity.SqlFileRole;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SqlFileRoleMapper extends BaseMapper<SqlFileRole> {
    @Insert("INSERT INTO sql_file_role (file_name, role) VALUES (#{fileName}, #{role}) "
            + "ON CONFLICT(file_name) DO UPDATE SET role = excluded.role")
    void store(@Param("fileName") String fileName, @Param("role") String role);
}
