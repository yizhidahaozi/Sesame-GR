package io.github.Dragon813.sesame.model.task.ancientTree;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.Dragon813.sesame.data.ModelFields;
import io.github.Dragon813.sesame.data.ModelGroup;
import io.github.Dragon813.sesame.data.modelFieldExt.BooleanModelField;
import io.github.Dragon813.sesame.data.modelFieldExt.SelectModelField;
import io.github.Dragon813.sesame.data.task.ModelTask;
import io.github.Dragon813.sesame.entity.AreaCode;
import io.github.Dragon813.sesame.model.base.TaskCommon;
import io.github.Dragon813.sesame.util.Log;
import io.github.Dragon813.sesame.util.MessageUtil;
import io.github.Dragon813.sesame.util.Status;
import io.github.Dragon813.sesame.util.TimeUtil;

import java.util.Calendar;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.concurrent.ThreadLocalRandom;

public class AncientTree extends ModelTask {
    private static final String TAG = AncientTree.class.getSimpleName();
    /** 单城市单轮保护上限，避免一次消耗过多能量 */
    private static final int MAX_PROTECT_PER_CITY = 6;

    @Override
    public String getName() {
        return "古树";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.FOREST;
    }

    private BooleanModelField ancientTreeOnlyWeek;
    private SelectModelField ancientTreeCityCodeList;

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(ancientTreeOnlyWeek = new BooleanModelField("ancientTreeOnlyWeek", "仅星期一、三、五运行保护古树",
                false));
        modelFields.addField(ancientTreeCityCodeList = new SelectModelField("ancientTreeCityCodeList", "古树区划代码列表",
                new LinkedHashSet<>(), AreaCode::getList));
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (!TaskCommon.IS_ENERGY_TIME && TaskCommon.IS_AFTER_8AM) {
            if (ancientTreeOnlyWeek == null || !Boolean.TRUE.equals(ancientTreeOnlyWeek.getValue())) {
                return true;
            }
            // 用系统常量判定星期，避免非中文系统下本地化文本永远匹配不上
            int dayOfWeek = Calendar.getInstance().get(Calendar.DAY_OF_WEEK);
            return dayOfWeek == Calendar.MONDAY
                    || dayOfWeek == Calendar.WEDNESDAY
                    || dayOfWeek == Calendar.FRIDAY;
        }
        return false;
    }

    @Override
    public void run() {
        try {
            Log.record("开始检测古树保护");
            ancientTree(ancientTreeCityCodeList == null ? null : ancientTreeCityCodeList.getValue());
        } catch (Throwable t) {
            Log.error(TAG, "start.run err:");
            Log.printStackTrace(TAG, t);
        }
    }

    private static void humanDelay(int min, int max) {
        TimeUtil.sleep(ThreadLocalRandom.current().nextInt(min, max + 1) * 1000L);
    }

    private static void ancientTree(Collection<String> ancientTreeCityCodeList) {
        try {
            if (ancientTreeCityCodeList == null || ancientTreeCityCodeList.isEmpty()) {
                Log.other(TAG + "⏭️未配置古树区划代码，跳过");
                return;
            }
            for (String cityCode : ancientTreeCityCodeList) {
                if (cityCode == null || cityCode.isEmpty() || !Status.canAncientTreeToday(cityCode)) {
                    continue;
                }
                ancientTreeProtect(cityCode);
                humanDelay(3, 6);
            }
        } catch (Throwable th) {
            Log.error(TAG, "ancientTree err:");
            Log.printStackTrace(TAG, th);
        }
    }

    private static void ancientTreeProtect(String cityCode) {
        try {
            humanDelay(2, 5);
            String resp = AncientTreeRpcCall.homePage(cityCode);
            if (resp == null) {
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONArray districtBriefInfoList = data == null ? null : data.optJSONArray("districtBriefInfoList");
            if (districtBriefInfoList == null) {
                return;
            }
            for (int i = 0; i < districtBriefInfoList.length(); i++) {
                JSONObject districtBriefInfo = districtBriefInfoList.optJSONObject(i);
                if (districtBriefInfo == null) {
                    continue;
                }
                int userCanProtectTreeNum = districtBriefInfo.optInt("userCanProtectTreeNum", 0);
                if (userCanProtectTreeNum < 1) {
                    continue;
                }
                JSONObject districtInfo = districtBriefInfo.optJSONObject("districtInfo");
                if (districtInfo == null) {
                    continue;
                }
                String districtCode = districtInfo.optString("districtCode", "");
                if (districtCode.isEmpty()) {
                    continue;
                }
                districtDetail(districtCode);
                humanDelay(2, 5);
            }
            Status.ancientTreeToday(cityCode);
        } catch (Throwable th) {
            Log.error(TAG, "ancientTreeProtect err:");
            Log.printStackTrace(TAG, th);
        }
    }

    private static void districtDetail(String districtCode) {
        try {
            String resp = AncientTreeRpcCall.districtDetail(districtCode);
            if (resp == null) {
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONArray ancientTreeList = data == null ? null : data.optJSONArray("ancientTreeList");
            if (ancientTreeList == null) {
                return;
            }
            JSONObject districtInfo = data.optJSONObject("districtInfo");
            if (districtInfo == null) {
                return;
            }
            String cityCode = districtInfo.optString("cityCode", "");
            String cityName = districtInfo.optString("cityName", "");
            String districtName = districtInfo.optString("districtName", "");
            int protectedCount = 0;
            for (int i = 0; i < ancientTreeList.length(); i++) {
                if (protectedCount >= MAX_PROTECT_PER_CITY) {
                    Log.other(TAG + "🛑单轮保护已达上限" + MAX_PROTECT_PER_CITY + "棵，停止");
                    break;
                }
                JSONObject ancientTreeItem = ancientTreeList.optJSONObject(i);
                if (ancientTreeItem == null || ancientTreeItem.optBoolean("hasProtected", false)) {
                    continue;
                }
                JSONObject ancientTreeControlInfo = ancientTreeItem.optJSONObject("ancientTreeControlInfo");
                if (ancientTreeControlInfo == null) {
                    continue;
                }
                int quota = ancientTreeControlInfo.optInt("quota", 0);
                int useQuota = ancientTreeControlInfo.optInt("useQuota", 0);
                if (quota <= useQuota) {
                    continue;
                }
                String itemId = ancientTreeItem.optString("projectId", "");
                if (itemId.isEmpty()) {
                    continue;
                }
                humanDelay(2, 5);
                String detailResp = AncientTreeRpcCall.projectDetail(itemId, cityCode);
                if (detailResp == null) {
                    continue;
                }
                JSONObject ancientTreeDetail = new JSONObject(detailResp);
                if (!MessageUtil.checkResultCode(TAG, ancientTreeDetail)) {
                    continue;
                }
                data = ancientTreeDetail.optJSONObject("data");
                if (data != null && data.optBoolean("canProtect", false)) {
                    int currentEnergy = data.optInt("currentEnergy", 0);
                    JSONObject ancientTree = data.optJSONObject("ancientTree");
                    if (ancientTree == null) {
                        continue;
                    }
                    String activityId = ancientTree.optString("activityId", "");
                    String projectId = ancientTree.optString("projectId", "");
                    JSONObject ancientTreeInfo = ancientTree.optJSONObject("ancientTreeInfo");
                    if (ancientTreeInfo == null) {
                        continue;
                    }
                    String name = ancientTreeInfo.optString("name", "");
                    int age = ancientTreeInfo.optInt("age", 0);
                    int protectExpense = ancientTreeInfo.optInt("protectExpense", 0);
                    cityCode = ancientTreeInfo.optString("cityCode", cityCode);
                    if (currentEnergy < protectExpense) {
                        break;
                    }
                    humanDelay(2, 4);
                    String protectResp = AncientTreeRpcCall.protect(activityId, projectId, cityCode);
                    if (protectResp != null && MessageUtil.checkResultCode(TAG, new JSONObject(protectResp))) {
                        protectedCount++;
                        Log.forest("保护古树🎐[" + cityName + "-" + districtName + "]#" + age + "年" + name + ",消耗能量" + protectExpense + "g");
                    }
                }
                humanDelay(3, 8);
            }
        } catch (Throwable th) {
            Log.error(TAG, "districtDetail err:");
            Log.printStackTrace(TAG, th);
        }
    }
}
