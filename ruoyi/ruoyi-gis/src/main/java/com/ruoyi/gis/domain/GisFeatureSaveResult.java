package com.ruoyi.gis.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量保存结果（API-501 出参）。
 *
 * <p>依据：详细设计 §6.9 代码 6-8。采用<b>部分成功</b>语义：
 * 逐条返回结果，失败的项带 code 与 msg，<b>不整批回滚</b>。</p>
 *
 * @author 项目实施组
 */
public class GisFeatureSaveResult {

    /** 本批条目结果 */
    public static class Item {
        private int index;
        private boolean ok;
        private String featureUuid;
        private Long fid;
        private Integer version;
        private Integer code;
        private String msg;

        public static Item success(int index, String uuid, Long fid, Integer version) {
            Item i = new Item();
            i.index = index;
            i.ok = true;
            i.featureUuid = uuid;
            i.fid = fid;
            i.version = version;
            return i;
        }

        public static Item failure(int index, Integer code, String msg) {
            Item i = new Item();
            i.index = index;
            i.ok = false;
            i.code = code;
            i.msg = msg;
            return i;
        }

        public int getIndex() { return index; }
        public void setIndex(int index) { this.index = index; }
        public boolean isOk() { return ok; }
        public void setOk(boolean ok) { this.ok = ok; }
        public String getFeatureUuid() { return featureUuid; }
        public void setFeatureUuid(String featureUuid) { this.featureUuid = featureUuid; }
        public Long getFid() { return fid; }
        public void setFid(Long fid) { this.fid = fid; }
        public Integer getVersion() { return version; }
        public void setVersion(Integer version) { this.version = version; }
        public Integer getCode() { return code; }
        public void setCode(Integer code) { this.code = code; }
        public String getMsg() { return msg; }
        public void setMsg(String msg) { this.msg = msg; }
    }

    private int saved;
    private int updated;
    private int failed;
    private List<Item> items = new ArrayList<>();

    public void addSaved(Item item) {
        saved++;
        items.add(item);
    }

    public void addUpdated(Item item) {
        updated++;
        items.add(item);
    }

    public void addFailed(Item item) {
        failed++;
        items.add(item);
    }

    public int getSaved() { return saved; }
    public int getUpdated() { return updated; }
    public int getFailed() { return failed; }
    public List<Item> getItems() { return items; }
}
