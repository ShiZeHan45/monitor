package com.szh.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.szh.monitor.entity.MsgSendLog;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface MsgSendLogMapper extends BaseMapper<MsgSendLog> {
    @Select("SELECT * FROM msg_send_log WHERE send_status=false order by create_time asc")
    List<MsgSendLog> findSendStatusFalse();

    @Delete("DELETE FROM msg_send_log WHERE send_date<#{date}")
    int clear(LocalDateTime date);

    @Update("UPDATE msg_send_log SET notify_contact_snapshot = json_set(COALESCE(notify_contact_snapshot, '{}'), "
            + "#{path}, json_object('id', #{id}, 'name', #{name})) "
            + "WHERE instr(',' || notify_users || ',', #{token}) > 0 "
            + "AND json_type(COALESCE(notify_contact_snapshot, '{}'), #{path}) IS NULL")
    int linkLegacyRecipient(@Param("token") String token, @Param("path") String path,
                            @Param("id") long id, @Param("name") String name);
}
