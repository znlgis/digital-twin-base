# host-types

宿主类型冻结区。

GeoLibre 的 `@geolibre/plugins` 未发布到 npm，插件编译所需的宿主类型需从上游 tag 同步：

```bash
# 升级宿主版本时（同步改 geolibre-image/VERSION）
cp build-cache/geolibre-src/packages/plugins/src/index.ts \
   geolibre-plugins/packages/host-types/index.ts
```

同时在此记录「插件版本—宿主版本」对应关系，见 `docs/design/I1-验证报告.md`。
