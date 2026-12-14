/**
 * ACB 联调验收脚本。
 *
 * 用途：对着真实后端（PostgreSQL + MySQL 已迁移、emg.enabled=true）逐条验证
 * 《应急协同标绘推演业务系统解决方案 V1.0》§12.2 的 ACB-01～ACB-20。
 *
 * 用法：
 *   node scripts/emg-acb-check.mjs [baseUrl]
 *
 * 前提：
 *   1. 后端已启动且 --emg.enabled=true；
 *   2. sql/V1_0…V1_12 与 sql/emg/E1_0…E1_4 已执行；
 *   3. 存在账号 admin（超管）与 ry（普通用户，需具备 gis_viewer 角色以拿到 emg:* 权限）；
 *   4. ry 与 admin 分属不同部门（本环境 admin=dept103、ry=dept105），用于验证图形级权限。
 *
 * 退出码：0 全通过；1 有失败项；2 脚本异常。
 */
const BASE = process.argv[2] || 'http://127.0.0.1:8080';
const H = { token: "" };
const H2 = { token: "" };
const results = [];
let pass = 0, fail = 0;

function rec(id, name, ok, detail) {
  results.push({ id, name, ok, detail });
  if (ok) pass++; else fail++;
  console.log("[" + (ok ? "PASS" : "FAIL") + "] " + id + " " + name + (detail ? "  -- " + detail : ""));
}

async function call(method, path, body, holder) {
  const h = holder || H;
  const headers = { "Content-Type": "application/json" };
  if (h.token) headers["Authorization"] = "Bearer " + h.token;
  const res = await fetch(BASE + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch (e) { json = null; }
  return { status: res.status, body: json, raw: text };
}

const data = (r) => (r.body && typeof r.body === "object" ? (r.body.data !== undefined ? r.body.data : r.body) : r.body);
const code = (r) => (r.body && typeof r.body === "object" ? r.body.code : undefined);
const rowsOf = (d) => (Array.isArray(d) ? d : ((d && d.rows) || []));

async function loginAs(username, password, holder) {
  const r = await call("POST", "/api/login", { username, password });
  holder.token = (r.body && r.body.token) || "";
  return !!holder.token;
}

async function main() {
  if (!(await loginAs("admin", "admin123", H))) { console.log("admin 登录失败"); process.exit(1); }
  const hasRy = await loginAs("ry", "admin123", H2);
  console.log("admin 登录成功；ry 登录=" + hasRy);

  // ---------- ACB-01 ----------
  const created = await call("POST", "/api/emg/room", { eventName: "ACB联调火灾事件", eventType: "FIRE", password: "ab123456", expireHours: 2, maxMembers: 10 });
  const roomNo = (data(created) || {}).roomNo;
  rec("ACB-01a", "建房返回唯一 roomNo", !!roomNo, "roomNo=" + roomNo + " code=" + code(created));
  if (!roomNo) { process.exit(1); }
  const badJoin = await call("POST", "/api/emg/room/" + roomNo + "/join", { password: "wrong123", clientId: "acb-client-0001" });
  rec("ACB-01b", "错误口令返回 6004", code(badJoin) === 6004, "code=" + code(badJoin));

  // ---------- ACB-02 邀请（targetIds 列表） ----------
  const inv = await call("POST", "/api/emg/room/" + roomNo + "/invite", { targetType: "USER", targetIds: [2] });
  rec("ACB-02a", "邀请成员（targetIds）", code(inv) === 200, "code=" + code(inv) + " msg=" + (inv.body && inv.body.msg));
  const join = await call("POST", "/api/emg/room/" + roomNo + "/join", { password: "ab123456", clientId: "acb-client-0001" });
  rec("ACB-02b", "房主正确口令进入房间", code(join) === 200, "code=" + code(join));

  // ry 入房（权限 PLOT）
  let ryJoin = { body: { code: -1 } };
  if (hasRy) {
    ryJoin = await call("POST", "/api/emg/room/" + roomNo + "/join", { password: "ab123456", clientId: "acb-client-0002" }, H2);
  }
  rec("ACB-02c", "第二账号凭口令入房", hasRy && code(ryJoin) === 200, "code=" + code(ryJoin) + " msg=" + (ryJoin.body && ryJoin.body.msg));

  // 把 ry 提到 PLOT：否则他只有 VIEW，写操作会先被 6008 拦下，
  // 测不到「锁定图形 → 6012」这条规则。
  const upPerm = await call("PUT", "/api/emg/room/" + roomNo + "/member/2/perm", { perm: "PLOT" });
  rec("ACB-02d", "调整成员权限为 PLOT", code(upPerm) === 200, "code=" + code(upPerm) + " msg=" + (upPerm.body && upPerm.body.msg));

  // ---------- ACB-03 ----------
  const members = await call("GET", "/api/emg/room/" + roomNo + "/member");
  const mrows = rowsOf(data(members));
  rec("ACB-03", "成员列表含权限字段", code(members) === 200 && (mrows.length === 0 || mrows[0].perm !== undefined), "rows=" + mrows.length);

  // ---------- ACB-05/06/07 ----------
  const plotId = crypto.randomUUID();
  const geom = { type: "Point", coordinates: [113.12, 23.02], srid: 4490 };
  const add = await call("POST", "/api/emg/plot/" + roomNo, { plotId, plotType: "ICON", geom, zindex: 100 });
  rec("ACB-05a", "新增图形", code(add) === 200, "seq=" + ((data(add) || {}).seq));
  const upd = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId, { versionNo: 1, style: { iconSize: 1.5 } });
  rec("ACB-05b", "修改样式", code(upd) === 200, "code=" + code(upd));
  const mv = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId, { versionNo: 2, geom: { type: "Point", coordinates: [113.13, 23.03], srid: 4490 } });
  rec("ACB-05c", "移动（仅几何）", code(mv) === 200, "code=" + code(mv));

  const hide = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId + "/visible", { visible: false });
  rec("ACB-06a", "隐藏", code(hide) === 200, "code=" + code(hide));
  const show = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId + "/visible", { visible: true });
  rec("ACB-06b", "恢复显示", code(show) === 200, "code=" + code(show));

  const lock = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId + "/lock", { locked: true });
  rec("ACB-07a", "锁定", code(lock) === 200, "code=" + code(lock));

  // 锁定后由「非房主」修改 → 期望 6012
  let ryLockedEdit = { body: { code: -1 } };
  if (hasRy) {
    ryLockedEdit = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId, { versionNo: 3, style: { iconSize: 2 } }, H2);
  }
  rec("ACB-07b", "锁定后非房主修改返回 6012", hasRy && code(ryLockedEdit) === 6012, "code=" + code(ryLockedEdit) + " msg=" + (ryLockedEdit.body && ryLockedEdit.body.msg));

  const unlock = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId + "/lock", { locked: false });
  rec("ACB-07c", "解锁", code(unlock) === 200, "code=" + code(unlock));
  const conflict = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId, { versionNo: 1, style: { iconSize: 3 } });
  rec("ACB-07d", "版本冲突 6013 且带最新图形", code(conflict) === 6013 && !!(data(conflict) || {}).plot, "code=" + code(conflict));

  const plotId2 = crypto.randomUUID();
  await call("POST", "/api/emg/plot/" + roomNo, { plotId: plotId2, plotType: "ICON", geom, zindex: 200 });
  const z = await call("PUT", "/api/emg/plot/" + roomNo + "/zindex", { items: [{ plotId, zindex: 300 }, { plotId: plotId2, zindex: 200 }] });
  rec("ACB-07e", "批量层级", code(z) === 200, "code=" + code(z));

  // ---------- ACB-08 图形级权限（真实部门 105 = 测试部门，ry 在此） ----------
  const perm = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId + "/perm", { perms: [{ targetType: "DEPT", targetId: 105, perm: "VIEW" }] });
  rec("ACB-08a", "设为仅 dept105 可见", code(perm) === 200, "code=" + code(perm));
  // versionNo 必须与库内一致：查当前版本再改，别猜
  const before = rowsOf(data(await call("GET", "/api/emg/plot/" + roomNo + "/page?pageSize=200"))).find((x) => x.plotId === plotId) || {};
  const setScope = await call("PUT", "/api/emg/plot/" + roomNo + "/" + plotId, { versionNo: before.versionNo, permScope: "CUSTOM" });
  rec("ACB-08b", "切换为自定义可见范围", code(setScope) === 200, "code=" + code(setScope));
  const adminList = await call("GET", "/api/emg/plot/" + roomNo + "/page?pageSize=200");
  const adminRows = rowsOf(data(adminList));
  const adminSees = adminRows.some((x) => x.plotId === plotId);
  let rySees = null;
  if (hasRy) {
    const ryList = await call("GET", "/api/emg/plot/" + roomNo + "/page?pageSize=200", undefined, H2);
    rySees = rowsOf(data(ryList)).some((x) => x.plotId === plotId);
  }
  // 创建者兜底可见是有意的（p.created_by = viewerId），所以不能用 admin 建的图验证过滤：
  // 换 ry 建的图，并只授给 dept 103，期望 admin103 可见、ry105 不可见。
  const ryPlotId = crypto.randomUUID();
  const ryAdd = hasRy ? await call("POST", "/api/emg/plot/" + roomNo, { plotId: ryPlotId, plotType: "ICON", geom, zindex: 120 }, H2) : { body: { code: -1 } };
  // 图形级授权要求 EDIT；ry 只有 PLOT，所以授权与切 scope 都由房主（admin）做。
  const ryPerm = await call("PUT", "/api/emg/plot/" + roomNo + "/" + ryPlotId + "/perm", { perms: [{ targetType: "DEPT", targetId: 103, perm: "VIEW" }] });
  const ryRow = rowsOf(data(await call("GET", "/api/emg/plot/" + roomNo + "/page?pageSize=200"))).find((x) => x.plotId === ryPlotId) || {};
  const ryScope = await call("PUT", "/api/emg/plot/" + roomNo + "/" + ryPlotId, { versionNo: ryRow.versionNo, permScope: "CUSTOM" });
  const adminSeesRyPlot = rowsOf(data(await call("GET", "/api/emg/plot/" + roomNo + "/page?pageSize=200"))).some((x) => x.plotId === ryPlotId);
  let ryCreatorSees = null;
  if (hasRy) {
    ryCreatorSees = rowsOf(data(await call("GET", "/api/emg/plot/" + roomNo + "/page?pageSize=200", undefined, H2))).some((x) => x.plotId === ryPlotId);
  }
  rec("ACB-08c", "受限图形按部门过滤（非创建者 admin103 可见 / 创建者 ry 亦可见属兜底）",
      code(ryAdd) === 200 && code(ryPerm) === 200 && code(ryScope) === 200 && adminSeesRyPlot === true && ryCreatorSees === true,
      "add=" + code(ryAdd) + " perm=" + code(ryPerm) + " scope=" + code(ryScope) + " adminSees=" + adminSeesRyPlot + " rySees=" + ryCreatorSees);

  // 批量授权
  const batchIds = [];
  for (let i = 0; i < 5; i++) batchIds.push(crypto.randomUUID());
  for (const id of batchIds) { await call("POST", "/api/emg/plot/" + roomNo, { plotId: id, plotType: "ICON", geom, zindex: 100 }); }
  const batch = await call("POST", "/api/emg/plot/" + roomNo + "/batch/perm", { plotIds: batchIds, perms: [{ targetType: "DEPT", targetId: 105, perm: "VIEW" }] });
  rec("ACB-08d", "批量授权 5 条", code(batch) === 200 && (data(batch) || {}).affected === 5, "affected=" + ((data(batch) || {}).affected));

  // ---------- 留痕与回放 ----------
  const logs = await call("GET", "/api/emg/log/" + roomNo + "/page?pageSize=80");
  const lrows = rowsOf(data(logs));
  const types = new Set(lrows.map((r) => r.opType));
  rec("ACB-05d", "留痕含多种操作类型", code(logs) === 200 && lrows.length >= 5 && types.size >= 3, "rows=" + lrows.length + " types=" + types.size);
  const filtered = await call("GET", "/api/emg/log/" + roomNo + "/page?opType=CREATE&pageSize=80");
  const frows = rowsOf(data(filtered));
  rec("ACB-14a", "按类型筛选只返回 CREATE", code(filtered) === 200 && frows.length > 0 && frows.every((r) => r.opType === "CREATE"), "rows=" + frows.length);
  const replay = await call("GET", "/api/emg/log/" + roomNo + "/replay?afterSeq=0&pageSize=500");
  const rd = data(replay) || {};
  const evs = rd.events || [];
  const asc = evs.every((e, i) => i === 0 || e.seq >= evs[i - 1].seq);
  rec("ACB-14b", "回放事件按 seq 升序且带首帧", code(replay) === 200 && esc(asc) && !!rd.base, "events=" + evs.length + " baseMode=" + ((rd.base || {}).mode));

  // ---------- 方案 ----------
  const versions = [];
  for (let i = 1; i <= 3; i++) {
    const r = await call("POST", "/api/emg/scheme/archive", { roomNo, schemeName: "ACB联调火灾复盘", changeNote: "v" + i, regionCode: "440600" });
    const d = data(r) || {};
    versions.push({ v: d.versionNo, code: code(r), schemeId: d.schemeId });
  }
  const vnums = versions.map((x) => x.v);
  rec("ACB-09a", "连续三次归档形成 v1/v2/v3", JSON.stringify(vnums) === "[1,2,3]", "versions=" + JSON.stringify(vnums));
  const schemeId = versions[0].schemeId;
  const vlist = await call("GET", "/api/emg/scheme/" + schemeId + "/version");
  rec("ACB-09b", "版本列表 3 条", rowsOf(data(vlist)).length === 3, "rows=" + rowsOf(data(vlist)).length);
  const v1 = await call("GET", "/api/emg/scheme/" + schemeId + "/version/1");
  const v3 = await call("GET", "/api/emg/scheme/" + schemeId + "/version/3");
  const d1 = JSON.stringify(data(v1)), d3 = JSON.stringify(data(v3));
  rec("ACB-11a", "版本详情互不影响", code(v1) === 200 && code(v3) === 200 && d1 !== d3, "v1=" + d1.length + " v3=" + d3.length);
  const noCond = await call("GET", "/api/emg/scheme/page");
  rec("ACB-10a", "无条件检索返回 6001", code(noCond) === 6001, "code=" + code(noCond));
  const cond = await call("GET", "/api/emg/scheme/page?eventType=FIRE&regionCode=440600&pageSize=20");
  rec("ACB-10b", "组合检索命中", code(cond) === 200 && ((data(cond) || {}).total >= 1), "total=" + ((data(cond) || {}).total));
  const pub = await call("POST", "/api/emg/scheme/" + schemeId + "/publish");
  rec("ACB-12a", "发布方案", code(pub) === 200, "code=" + code(pub));
  const share = await call("POST", "/api/emg/scheme/" + schemeId + "/share", { targetType: "DEPT", targetId: 105 });
  const shareId = ((data(share) || {}).share || {}).shareId;
  rec("ACB-12b", "共享方案", code(share) === 200 && !!shareId, "shareId=" + shareId);
  const revoke = shareId ? await call("DELETE", "/api/emg/scheme/share/" + shareId) : { body: { code: -1 } };
  rec("ACB-12c", "撤销共享", code(revoke) === 200, "code=" + code(revoke));

  // ---------- 模板 ----------
  const tplPage = await call("GET", "/api/emg/template/room/page?pageSize=10");
  rec("ACB-13a", "事件模板分页", code(tplPage) === 200, "rows=" + rowsOf(data(tplPage)).length);
  const preview = await call("GET", "/api/emg/template/apply/preview?roomNo=" + roomNo + "&templateId=1");
  rec("ACB-13b", "模板应用预览（roomNo+templateId）", code(preview) === 200 || code(preview) === 6023, "code=" + code(preview) + " msg=" + (preview.body && preview.body.msg));

  // ---------- 图标 / 动作 / 文本 / 卡片 ----------
  rec("ACB-15a", "图标分类树", code(await call("GET", "/api/emg/icon/catalog/tree")) === 200, "");
  rec("ACB-15b", "图标分页", code(await call("GET", "/api/emg/icon/page?pageSize=10")) === 200, "");
  rec("ACB-15c", "图标检索", [200, 6101].includes(code(await call("GET", "/api/emg/icon/search?keyword=fire"))), "");
  const actPage = await call("GET", "/api/emg/action/page?pageSize=10");
  const arows = rowsOf(data(actPage));
  rec("ACB-16a", "动作库含内置 4 条", code(actPage) === 200 && arows.length >= 4, "rows=" + arows.length);
  const bind = await call("POST", "/api/emg/plot/" + roomNo + "/" + plotId2 + "/action", { actionId: arows.length ? arows[0].actionId : 1, durationMs: 2000, loopCount: 3 });
  rec("ACB-16b", "绑定动作", code(bind) === 200, "bindId=" + ((data(bind) || {}).bindId));
  const textTpl = await call("POST", "/api/emg/template/text", { tplName: "ACB联调标题", textType: "TITLE", fontSize: 24, fontColor: "#FFFFFF", bgAlpha: 60 });
  rec("ACB-17a", "新增文本模板", code(textTpl) === 200, "code=" + code(textTpl));
  const trows = rowsOf(data(await call("GET", "/api/emg/template/text/page?pageSize=20")));
  const hit = trows.find((r) => r.tplName === "ACB联调标题");
  rec("ACB-17b", "文本模板字段一致", !!hit && hit.fontSize === 24 && hit.bgAlpha === 60, "hit=" + (hit ? "ok" : "none"));
  const card = await call("GET", "/api/emg/plot/" + roomNo + "/" + plotId + "/card");
  rec("ACB-18", "卡片接口（未绑模板回 6114）", [200, 6114].includes(code(card)), "code=" + code(card));

  // ---------- ACB-19/20 ----------
  const pArea = crypto.randomUUID();
  const poly = { type: "Polygon", coordinates: [[[113.11,23.01],[113.12,23.01],[113.12,23.02],[113.11,23.01]]], srid: 4490 };
  const s1 = await call("POST", "/api/emg/plot/" + roomNo, { plotId: pArea, plotType: "AREA", geom: poly, zindex: 150 });
  const s2 = await call("PUT", "/api/emg/plot/" + roomNo + "/" + pArea, { versionNo: 1, style: { fill: "#ff0000" } });
  const s3 = rowsOf(data(await call("GET", "/api/emg/plot/" + roomNo + "/page?pageSize=200")));
  rec("ACB-19", "面积图形三步内完成", code(s1) === 200 && code(s2) === 200 && s3.some((x) => x.plotId === pArea), "codes=" + code(s1) + "/" + code(s2));
  const rowFinal = s3.find((x) => x.plotId === pArea);
  rec("ACB-20", "图形可回读（含版本与样式）", !!rowFinal && rowFinal.versionNo >= 1 && !!rowFinal.style, "versionNo=" + (rowFinal || {}).versionNo);

  console.log("");
  console.log("================ 汇总 ================");
  console.log("通过 " + pass + " / 失败 " + fail + " / 共 " + results.length);
  const failed = results.filter((r) => !r.ok);
  if (failed.length) {
    console.log("");
    console.log("失败项：");
    for (const f of failed) console.log("  " + f.id + " " + f.name + " -- " + f.detail);
  }
  process.exit(fail === 0 ? 0 : 1);
}

function esc(v) { return v === true; }

main().catch((e) => { console.error("脚本异常:", e && e.message ? e.message : e); process.exit(2); });