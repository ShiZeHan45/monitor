package com.szh.monitor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sql_file_notify")
public class SqlFileNotify {
    @TableId(type = IdType.AUTO)
    private Long id;

    //SQL文件名（唯一）
    private String sqlFileName;

    //通知人员（企业微信userid或手机号，逗号分隔）
    private String notifyUsers;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
