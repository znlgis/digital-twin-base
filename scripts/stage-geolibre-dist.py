import os, re, shutil, json, sys

DIST = r'D:/work/code/FsGisDev/digital-twin-base/geolibre-image/build-cache/geolibre-src/apps/geolibre-desktop/dist'
PLUGINS_SRC = r'D:/work/code/FsGisDev/digital-twin-base/geolibre-image/build-cache/plugins'
TARGET = r'D:/work/code/FsGisDev/digital-twin-base/geolibre-image/build-cache/dist-offline'
CSS_SRC = r'D:/work/code/FsGisDev/digital-twin-base/geolibre-image/embed-custom.css'
NAMES = ['geolibre-3d-tools','geolibre-compare','geolibre-feature-panel','geolibre-layer-catalog','geolibre-print-helper','geolibre-quick-add','geolibre-scene-link','geolibre-symbols']

if os.path.exists(TARGET):
    shutil.rmtree(TARGET)
shutil.copytree(DIST, TARGET)

# 8 个插件目录
pd = os.path.join(TARGET, 'plugins')
shutil.rmtree(pd, ignore_errors=True)
os.makedirs(pd)
for n in NAMES:
    shutil.copytree(os.path.join(PLUGINS_SRC, n), os.path.join(pd, n))

# embed-custom.css（只留「视图」菜单）
shutil.copyfile(CSS_SRC, os.path.join(TARGET, 'embed-custom.css'))

# 插件清单数组：8 项
arr = '[' + ','.join('"plugins/%s/plugin.json"' % n for n in NAMES) + ']'
patched = []
for f in os.listdir(os.path.join(TARGET, 'assets')):
    if f.startswith('usePlugins-') and f.endswith('.js'):
        p = os.path.join(TARGET, 'assets', f)
        data = open(p, 'r', encoding='utf-8', errors='replace').read()
        new, n = re.subn(r'var \w{1,4}=\[[^]]*\]', 'var ds=' + arr, data, count=1)
        if n:
            open(p, 'w', encoding='utf-8').write(new)
            patched.append(f)

print('patched:', patched)
print('plugins:', sorted(os.listdir(pd)))
print('css exists:', os.path.exists(os.path.join(TARGET, 'embed-custom.css')))
print('size MB:', round(sum(os.path.getsize(os.path.join(r, f)) for r, _, fs in os.walk(TARGET) for f in fs) / 1048576, 1))
