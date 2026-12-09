package com.szh.monitor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("push_recipient")
public class PushRecipient {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String mobile;
}
