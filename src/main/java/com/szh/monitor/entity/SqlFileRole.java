package com.szh.monitor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("sql_file_role")
public class SqlFileRole {
    @TableId(type = IdType.INPUT)
    private String fileName;
    private String role;
}
