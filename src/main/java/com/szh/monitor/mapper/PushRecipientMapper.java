package com.szh.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.szh.monitor.entity.PushRecipient;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PushRecipientMapper extends BaseMapper<PushRecipient> {
    @Delete("DELETE FROM push_recipient WHERE id = #{id} AND NOT EXISTS (SELECT 1 FROM sql_file_notify f "
            + "WHERE instr(',' || f.recipient_ids || ',', ',' || push_recipient.id || ',') > 0 "
            + "OR instr(',' || f.notify_users || ',', ',' || push_recipient.mobile || ',') > 0)")
    int deleteIfUnused(@Param("id") long id);
}
