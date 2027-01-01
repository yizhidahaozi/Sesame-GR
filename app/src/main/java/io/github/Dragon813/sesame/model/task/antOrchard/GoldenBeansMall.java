package io.github.Dragon813.sesame.model.task.antOrchard;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import io.github.Dragon813.sesame.entity.AlipayGoldenBeansMallItem;
import io.github.Dragon813.sesame.util.Log;
import io.github.Dragon813.sesame.util.MessageUtil;
import io.github.Dragon813.sesame.util.Status;
import io.github.Dragon813.sesame.util.TimeUtil;
import io.github.Dragon813.sesame.util.idMap.GoldenBeansMallItemMap;

/**
 * 金豆商城（芭芭农场金豆罐兑换页）权益兑换。
 * <p>
 * 纯金豆判据：多数商品带 moneyPrice（0.01 元附加费），纯金豆商品没有该字段。
 * 所需罐数 = price.cent / 100，余额取主页 jarInfo.jarCount。
 * 兑换按 itemInfoVOList[].skuModelList[] 的 spuId + skuId 提交。
 */
public final class GoldenBeansMall {

    private static final String TAG = "GoldenBean";
    /** 可兑状态每天变化，目录每天最多同步一次 */
    private static final String FLAG_CATALOGUE = "GoldenBean::mallCatalogue";
    /** 每日兑换次数标记前缀（按商品名） */
    private static final String FLAG_EXCHANGE_PREFIX = "GoldenBean::mallExchange::";
    /** 单轮兑换次数封顶，防止勾选过多时连续下单 */
    private static final int MAX_EXCHANGE_PER_RUN = 5;
    private static final int PAGE_SIZE = 20;

    private GoldenBeansMall() {
    }

    /** 同步候选并兑换已勾选的商品；列表每天同步，兑换受开关控制 */
    public static void run(Map<String, Integer> selected, boolean exchangeEnabled, int jarCount) {
        try {
            JSONArray items = fetchItems();
            if (items == null) {
                return;
            }
            syncCatalogue(items);
            if (!exchangeEnabled || selected == null || selected.isEmpty()) {
                return;
            }
            int exchanged = 0;
            for (int i = 0; i < items.length() && exchanged < MAX_EXCHANGE_PER_RUN; i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String name = item.optString("spuName", "");
                if (name.isEmpty() || !selected.containsKey(name)) {
                    continue;
                }
                Integer limit = selected.get(name);
                if (exchange(item, limit == null ? 0 : limit, jarCount)) {
                    exchanged++;
                }
            }
            Log.other(TAG + "金豆商城🛒本轮兑换[" + exchanged + "]项");
        } catch (Throwable th) {
            Log.error(TAG, "goldenBeansMall err:");
            Log.printStackTrace(TAG, th);
        }
    }

    private static void humanDelay(int min, int max) {
        TimeUtil.sleep(ThreadLocalRandom.current().nextInt(min, max + 1) * 1000L);
    }

    /** 拉取商城商品并摊平为兑换视图（每个 spu 只取第一个规格） */
    private static JSONArray fetchItems() throws JSONException {
        humanDelay(2, 5);
        String resp = GoldenBeanRpcCall.mallItems(0, PAGE_SIZE);
        if (resp == null) {
            return null;
        }
        JSONObject jo = new JSONObject(resp);
        if (!MessageUtil.checkSuccess(TAG, jo)) {
            Log.other(TAG + "金豆商城⚠️商品列表获取失败[" + jo.optString("resultDesc", jo.optString("desc", "")) + "]");
            return null;
        }
        JSONArray itemList = jo.optJSONArray("itemInfoVOList");
        if (itemList == null) {
            JSONObject data = jo.optJSONObject("data");
            itemList = data == null ? null : data.optJSONArray("itemInfoVOList");
        }
        if (itemList == null) {
            Log.other(TAG + "金豆商城⚠️商品列表结构异常");
            return null;
        }
        JSONArray result = new JSONArray();
        for (int i = 0; i < itemList.length(); i++) {
            JSONObject spu = itemList.optJSONObject(i);
            if (spu == null) {
                continue;
            }
            JSONArray skuList = spu.optJSONArray("skuModelList");
            if (skuList == null || skuList.length() == 0) {
                continue;
            }
            JSONObject sku = skuList.optJSONObject(0);
            if (sku == null) {
                continue;
            }
            JSONObject price = sku.optJSONObject("price");
            JSONObject moneyPrice = sku.optJSONObject("moneyPrice");
            JSONObject view = new JSONObject();
            view.put("spuName", spu.optString("spuName", ""));
            view.put("spuId", spu.optString("spuId", ""));
            view.put("skuId", sku.optString("skuId", ""));
            view.put("skuName", sku.optString("skuName", ""));
            view.put("cost", price != null ? price.optInt("cent", -1) / 100 : -1);
            view.put("needMoney", moneyPrice != null && moneyPrice.optInt("cent", 0) > 0);
            view.put("dayLeft", sku.optInt("userDayLeftAmount", -1));
            result.put(view);
        }
        return result;
    }

    /** 登记可兑商品为配置候选；用 spuName 作键，避免每日次数变化导致勾选失效 */
    private static void syncCatalogue(JSONArray items) throws JSONException {
        if (Status.hasFlagToday(FLAG_CATALOGUE)) {
            return;
        }
        GoldenBeansMallItemMap.load();
        int added = 0;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String name = item.optString("spuName", "");
            if (name.isEmpty() || GoldenBeansMallItemMap.get(name) != null) {
                continue;
            }
            GoldenBeansMallItemMap.add(name, name);
            added++;
        }
        if (added > 0 && GoldenBeansMallItemMap.save()) {
            AlipayGoldenBeansMallItem.clear();
            Log.other(TAG + "同步权益🉑金豆商城可兑列表[新增" + added + "]");
        }
        Status.flagToday(FLAG_CATALOGUE);
    }

    /** 兑换单个商品：纯金豆与当日次数过滤 → 每日限次 → 罐余额预检 → canBuy → 订单回查 */
    private static boolean exchange(JSONObject item, int dailyLimit, int jarCount) {
        String name = item.optString("spuName", "");
        String spuId = item.optString("spuId", "");
        String skuId = item.optString("skuId", "");
        int cost = item.optInt("cost", -1);
        int dayLeft = item.optInt("dayLeft", -1);
        if (spuId.isEmpty() || skuId.isEmpty()) {
            return false;
        }
        if (item.optBoolean("needMoney", false)) {
            Log.other(TAG + "金豆商城⏭️跳过需附加人民币商品[" + name + "]");
            return false;
        }
        if (dayLeft == 0) {
            Log.other(TAG + "金豆商城⏭️今日已兑完[" + name + "]");
            return false;
        }
        String flag = FLAG_EXCHANGE_PREFIX + name;
        if (dailyLimit > 0) {
            int done = Status.getCountToday(flag);
            if (done >= dailyLimit) {
                Log.other(TAG + "金豆商城⏭️已达每日兑换次数[" + name + "#" + done + "/" + dailyLimit + "]");
                return false;
            }
        }
        if (cost > 0 && jarCount >= 0 && jarCount < cost) {
            Log.other(TAG + "金豆商城⏭️金豆罐不足[" + name + "]#需[" + cost + "罐]余[" + jarCount + "罐]");
            return false;
        }
        try {
            humanDelay(3, 8);
            int before = orderCount();
            String resp = GoldenBeanRpcCall.mallExchange(spuId, skuId);
            if (resp == null) {
                Log.other(TAG + "金豆商城⚠️兑换无返回[" + name + "]");
                return false;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                Log.other(TAG + "金豆商城🎁兑换失败[" + name + "]#" + jo.optString("resultDesc", jo.optString("desc", "")));
                return false;
            }
            JSONObject data = jo.optJSONObject("data");
            boolean hasCanBuyAtRoot = jo.has("canBuy");
            boolean hasCanBuyInData = data != null && data.has("canBuy");
            boolean canBuy = hasCanBuyAtRoot ? jo.optBoolean("canBuy", false)
                    : (hasCanBuyInData && data.optBoolean("canBuy", false));
            if (!canBuy) {
                Log.other(TAG + "金豆商城⏭️服务端判定不可兑[" + name + "]#"
                        + (hasCanBuyAtRoot || hasCanBuyInData ? "canBuy=false" : "响应未返回canBuy字段"));
                return false;
            }
            String orderNo = jo.optString("orderNo", "");
            if (orderNo.isEmpty() && data != null) {
                orderNo = data.optString("orderNo", "");
            }
            if (orderNo.isEmpty()) {
                int after = orderCount();
                if (after <= before) {
                    Log.other(TAG + "金豆商城⚠️兑换未落单[" + name + "]#订单数未增加");
                    return false;
                }
            }
            Log.farm("金豆商城🎁兑换[" + name + "]#花费[" + cost + "罐]#订单[" + orderNo + "]");
            Status.incrCountToday(flag);
            humanDelay(5, 10);
            return true;
        } catch (Throwable th) {
            Log.error(TAG, "goldenBeansMallExchange err:");
            Log.printStackTrace(TAG, th);
            return false;
        }
    }

    private static int orderCount() throws JSONException {
        humanDelay(1, 3);
        String resp = GoldenBeanRpcCall.mallOrders(1, 20);
        if (resp == null) {
            return 0;
        }
        JSONObject jo = new JSONObject(resp);
        JSONArray orders = jo.optJSONArray("orderInfos");
        if (orders == null) {
            JSONObject data = jo.optJSONObject("data");
            orders = data == null ? null : data.optJSONArray("orderInfos");
        }
        return orders == null ? 0 : orders.length();
    }
}
