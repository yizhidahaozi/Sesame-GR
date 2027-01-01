package io.github.Dragon813.sesame.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.Dragon813.sesame.util.idMap.MemberAdTaskListMap;

public class AlipayMemberAdTaskList extends IdAndName {
    private static List<AlipayMemberAdTaskList> list;

    public AlipayMemberAdTaskList(String i, String n) {
        id = i;
        name = n;
    }

    public static List<AlipayMemberAdTaskList> getList() {
        if (list == null) {
            list = new ArrayList<>();
            for (Map.Entry<String, String> entry : MemberAdTaskListMap.getMap().entrySet()) {
                list.add(new AlipayMemberAdTaskList(entry.getKey(), entry.getValue()));
            }
        }
        return list;
    }

    public static void clear() {
        list = null;
    }
}
