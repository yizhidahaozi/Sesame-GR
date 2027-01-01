package io.github.Dragon813.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import io.github.Dragon813.sesame.entity.AlipayMemberAdTaskList;
import io.github.Dragon813.sesame.util.Log;
import io.github.Dragon813.sesame.util.MessageUtil;
import io.github.Dragon813.sesame.util.Status;
import io.github.Dragon813.sesame.util.TimeUtil;
import io.github.Dragon813.sesame.util.idMap.MemberAdTaskListMap;

/**
 * 会员广告任务：从会员签到任务页筛选广告任务（adTask=true 且无 targetBusiness），
 * 按「申请 → 模拟浏览约 15 秒 → 完成」执行，独立开关与黑名单，与新版会员任务互不干扰。
 * <p>严格拟人化：单轮最多 3 个，每步带随机延时；命中 1009「人气太旺」立即退避，当日不再重试。
 */
public final class MemberAdTask {

    private static final String TAG = "MemberAdTask";
    private static final String FLAG_RATE_LIMITED = "MemberAdTask::rateLimited";
    private static final String FLAG_DONE_PREFIX = "MemberAdTask::done::";
    private static final int MAX_PER_RUN = 3;

    private MemberAdTask() {
    }

    private static void humanDelay(int min, int max) {
        TimeUtil.sleep(ThreadLocalRandom.current().nextInt(min, max + 1) * 1000L);
    }

    private static JSONObject parse(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable t) {
            Log.error(TAG, "响应解析失败:" + raw.substring(0, Math.min(raw.length(), 200)));
            return null;
        }
    }

    private static boolean rateLimited(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if ("1009".equals(jo.optString("error", "")) || "1009".equals(jo.optString("errorTip", ""))) {
            return true;
        }
        return jo.optString("errorMessage", "").contains("人气太旺");
    }

    private static boolean adOk(JSONObject jo) {
        return jo != null && (jo.optBoolean("success") || "SUCCESS".equals(jo.optString("resultCode")));
    }

    /** 广告任务判定：adTask=true 且无 targetBusiness */
    private static boolean isAdTask(JSONObject task) {
        if (task == null || !task.optBoolean("adTask")) {
            return false;
        }
        JSONObject cfg = task.optJSONObject("taskConfigInfo");
        if (cfg == null) {
            cfg = task.optJSONObject("simpleTaskConfig");
        }
        JSONArray tb = cfg == null ? null : cfg.optJSONArray("targetBusiness");
        if (tb == null || tb.length() == 0) {
            tb = task.optJSONArray("targetBusiness");
        }
        if (tb != null && tb.length() > 0) {
            return false;
        }
        return task.optString("targetBusiness", "").isEmpty();
    }

    public static void run(Set<String> blackList) {
        try {
            if (Status.hasFlagToday(FLAG_RATE_LIMITED)) {
                return;
            }
            humanDelay(2, 6);
            String raw = AntMemberRpcCall.signPageTaskList();
            JSONObject jo = parse(raw);
            if (jo == null || rateLimited(jo)) {
                if (rateLimited(jo)) {
                    Log.other("会员广告任务⛔触发1009限流警告，今日不再尝试");
                    Status.flagToday(FLAG_RATE_LIMITED);
                } else {
                    Log.other("会员广告任务⚠️任务列表无返回");
                }
                return;
            }
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONArray categories = jo.optJSONArray("categoryTaskList");
            if (categories == null || categories.length() == 0) {
                return;
            }
            MemberAdTaskListMap.load();
            int added = 0;
            int done = 0;
            outer:
            for (int i = 0; i < categories.length(); i++) {
                JSONObject category = categories.optJSONObject(i);
                if (category == null) {
                    continue;
                }
                JSONArray tasks = category.optJSONArray("taskList");
                if (tasks == null) {
                    continue;
                }
                for (int j = 0; j < tasks.length(); j++) {
                    JSONObject task = tasks.optJSONObject(j);
                    if (!isAdTask(task)) {
                        continue;
                    }
                    JSONObject config = task.optJSONObject("taskConfigInfo");
                    if (config == null) {
                        config = task.optJSONObject("simpleTaskConfig");
                    }
                    if (config == null) {
                        continue;
                    }
                    String name = config.optString("name", "");
                    if (name.isEmpty()) {
                        name = config.optString("title", "");
                    }
                    if (name.isEmpty()) {
                        continue;
                    }
                    if (MemberAdTaskListMap.get(name) == null) {
                        MemberAdTaskListMap.add(name, name);
                        added++;
                    }
                    if (blackList != null && blackList.contains(name)) {
                        continue;
                    }
                    if (Status.hasFlagToday(FLAG_DONE_PREFIX + name)) {
                        continue;
                    }
                    if (doAdTask(task, config, name)) {
                        done++;
                        Status.flagToday(FLAG_DONE_PREFIX + name);
                        if (done >= MAX_PER_RUN) {
                            break outer;
                        }
                    } else if (Status.hasFlagToday(FLAG_RATE_LIMITED)) {
                        break outer;
                    }
                }
            }
            if (added > 0 && MemberAdTaskListMap.save()) {
                AlipayMemberAdTaskList.clear();
                Log.record("同步任务🉑会员广告任务列表[新增" + added + "]");
            }
            if (done > 0) {
                Log.other("会员广告任务🎖️本轮完成[" + done + "]项");
            }
        } catch (Throwable t) {
            Log.error(TAG, "run err:");
            Log.printStackTrace(TAG, t);
        }
    }

    private static boolean doAdTask(JSONObject task, JSONObject config, String name) {
        try {
            JSONObject extMap = task.optJSONObject("lightsAdExtMap");
            if (extMap == null) {
                Log.record("会员广告任务⏭️跳过[" + name + "]#缺少扩展参数");
                return false;
            }
            String bizId = extMap.optString("bizId", "");
            String adId = extMap.optString("adId", "");
            if (bizId.isEmpty() || adId.isEmpty()) {
                Log.record("会员广告任务⏭️跳过[" + name + "]#缺少bizId/adId");
                return false;
            }
            int awardNum = 0;
            try {
                awardNum = Integer.parseInt(taskAwardPoint(config));
            } catch (Throwable ignored) {
            }

            humanDelay(3, 8);
            String applyRaw = AntMemberRpcCall.applyAdTask(bizId, adId, awardNum, extMap);
            JSONObject applyJo = parse(applyRaw);
            if (rateLimited(applyJo)) {
                Log.other("会员广告任务⛔触发1009限流警告，立即停止本轮");
                Status.flagToday(FLAG_RATE_LIMITED);
                return false;
            }
            if (!adOk(applyJo)) {
                MessageUtil.checkResultCodeAndMarkTaskBlackList("MemberAdTaskList", name, applyJo);
                Log.record("会员广告任务⏭️跳过[" + name + "]#申请失败");
                return false;
            }
            // 广告任务需浏览一段时间(约15秒)后才能完成
            int browseSeconds = config.optInt("browseSeconds", 15);
            humanDelay(Math.max(browseSeconds, 15), Math.max(browseSeconds, 15) + 8);
            String finishRaw = AntMemberRpcCall.finishAdTask(bizId);
            JSONObject finishJo = parse(finishRaw);
            if (rateLimited(finishJo)) {
                Log.other("会员广告任务⛔触发1009限流警告，立即停止本轮");
                Status.flagToday(FLAG_RATE_LIMITED);
                return false;
            }
            if (!adOk(finishJo)) {
                MessageUtil.checkResultCodeAndMarkTaskBlackList("MemberAdTaskList", name, finishJo);
                Log.record("会员广告任务⏭️跳过[" + name + "]#完成失败");
                return false;
            }
            Log.other("会员广告任务🎖️完成[" + name + "]#获得[" + awardNum + "积分]");
            humanDelay(5, 10);
            return true;
        } catch (Throwable t) {
            Log.error(TAG, "doAdTask err:");
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    private static String taskAwardPoint(JSONObject config) {
        JSONObject awardParam = config.optJSONObject("awardParam");
        if (awardParam != null) {
            return awardParam.optString("awardParamPoint", "");
        }
        JSONArray stageVOList = config.optJSONArray("stageVOList");
        if (stageVOList != null && stageVOList.length() > 0) {
            JSONObject stage = stageVOList.optJSONObject(0);
            if (stage != null) {
                JSONObject stageAwardParam = stage.optJSONObject("awardParam");
                if (stageAwardParam != null) {
                    return stageAwardParam.optString("awardParamPoint", "");
                }
            }
        }
        return "";
    }
}
