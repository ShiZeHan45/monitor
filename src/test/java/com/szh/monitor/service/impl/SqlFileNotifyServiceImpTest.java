package com.szh.monitor.service.impl;

import com.szh.monitor.entity.SqlFileNotify;
import com.szh.monitor.mapper.SqlFileNotifyMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SqlFileNotifyServiceImpTest {

    @Mock
    private SqlFileNotifyMapper mapper;

    @InjectMocks
    private SqlFileNotifyServiceImp service;

    @Test
    void getByFileNameShouldReturnConfig() {
        SqlFileNotify n = new SqlFileNotify();
        n.setSqlFileName("a.sql");
        n.setNotifyUsers("zhangsan,13800138000");
        when(mapper.selectOne(any())).thenReturn(n);

        SqlFileNotify result = service.getByFileName("a.sql");

        assertEquals("zhangsan,13800138000", result.getNotifyUsers());
    }

    @Test
    void getByFileNameShouldReturnNullWhenAbsent() {
        when(mapper.selectOne(any())).thenReturn(null);

        assertNull(service.getByFileName("x.sql"));
    }

    @Test
    void saveNotifyShouldNormalizeAndDeduplicateUsers() {
        service.saveNotify("a.sql", "u1， u2\r\n\t13800138000,u1");
        verify(mapper).upsert(eq("a.sql"), eq("u1,u2,13800138000"), any());
    }

    @Test
    void saveNotifyShouldDeleteWhenUsersCleared() {
        service.saveNotify("a.sql", " ，,\r\n");
        verify(mapper).delete(any());
    }

    @Test
    void saveNotifyShouldRejectMentionAll() {
        assertThrows(IllegalArgumentException.class, () -> service.saveNotify("a.sql", "@all"));
    }

    @Test
    void listAllShouldDelegateToMapper() {
        when(mapper.selectList(any())).thenReturn(Collections.emptyList());

        List<SqlFileNotify> all = service.listAll();

        assertNotNull(all);
    }
}
