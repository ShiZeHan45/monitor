package com.szh.monitor.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.szh.monitor.entity.PushRecipient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class PushContactSnapshot {
    private static final ObjectMapper JSON = new ObjectMapper();

    private PushContactSnapshot() {
    }

    public static String capture(Map<String, PushRecipient> contacts) {
        if (contacts == null || contacts.isEmpty()) return null;
        ObjectNode snapshot = JSON.createObjectNode();
        contacts.forEach((mobile, person) -> {
            ObjectNode entry = snapshot.putObject(mobile);
            entry.put("id", person.getId());
            entry.put("name", person.getName());
        });
        return snapshot.toString();
    }

    public static List<String> display(String recipients, String snapshot) {
        JsonNode contacts = null;
        if (snapshot != null) {
            try {
                contacts = JSON.readTree(snapshot);
            } catch (IOException e) {
                // 历史记录即使缺少快照也仍可展示。
            }
        }
        List<String> names = new ArrayList<>();
        for (String address : NotifyUsers.parse(recipients)) {
            String name = contacts == null ? "" : contacts.path(address).path("name").asText("");
            names.add(name.isEmpty() ? unregistered(address) : name);
        }
        return names;
    }

    private static String unregistered(String address) {
        if (address.matches("\\d{11}")) {
            return address.substring(0, 3) + "****" + address.substring(7) + "（未维护）";
        }
        return address + "（旧账号）";
    }
}
