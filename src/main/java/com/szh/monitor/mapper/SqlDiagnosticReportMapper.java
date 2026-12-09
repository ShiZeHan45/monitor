package com.szh.monitor.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SqlDiagnosticReportMapper {
    @Insert("INSERT INTO sql_diagnostic_report (token, expires_at, report_json) VALUES (#{token}, #{expiresAt}, #{json})")
    void insert(@Param("token") String token, @Param("expiresAt") long expiresAt, @Param("json") String json);

    @Select("SELECT report_json FROM sql_diagnostic_report WHERE token = #{token} AND expires_at > #{now}")
    String findActive(@Param("token") String token, @Param("now") long now);

    @Delete("DELETE FROM sql_diagnostic_report WHERE expires_at <= #{now}")
    int deleteExpired(@Param("now") long now);
}
