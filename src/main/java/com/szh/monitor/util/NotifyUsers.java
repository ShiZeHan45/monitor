package com.szh.monitor.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class NotifyUsers {
    private NotifyUsers() {
    }

    public static List<String> parse(String raw) {
        if (raw == null) return Collections.emptyList();
        Set<String> users = new LinkedHashSet<>();
        for (String part : raw.split("[,，\\s]+")) {
            if (!part.isEmpty()) users.add(part);
        }
        return new ArrayList<>(users);
    }
}
