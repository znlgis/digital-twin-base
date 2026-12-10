/* ============================================================================
 * 卸载用 Service Worker（替换上游生成的 sw.js）
 *
 * 【为什么需要这个文件】
 * 上游 GeoLibre 是 PWA，构建时生成 Workbox SW，用 precacheAndRoute 预缓存
 * index.html 与全部静态资源。当我们在镜像层修改 index.html（注入自定义
 * embed-custom.css）后，问题出现了：
 *
 *   浏览器仍由旧 SW 提供服务 → 返回**旧的 index.html** → 新的 CSS 引用不存在
 *   → Ctrl+Shift+R 也无效（硬刷新只绕过 HTTP 缓存，绕不过 SW）
 *
 * 这是鸡生蛋问题：让页面执行"注销 SW"的脚本，得先能拿到新页面；
 * 而新页面正好被旧 SW 挡住。
 *
 * 【解法】
 * 把 sw.js 换成本文件。浏览器每次导航会检查 sw.js 是否有变化
 * （sw.js 自身不走 HTTP 缓存），发现变化 → 安装本 SW →
 * activate 时清空所有 Cache Storage、注销自己、让所有页面重新加载。
 *
 * 之后页面不再受 SW 控制，请求直达网络，拿到新的 index.html。
 *
 * 【之后会怎样】
 * 页面里的 registerSW() 仍会尝试注册 /sw.js，注册后本 SW 立刻又注销自己，
 * 形成"注册 → 注销"的稳定循环，不会残留缓存，也无副作用。
 * 若想彻底消除这个循环，需在构建期设 GEOLIBRE_EMBED=1（上游为此场景
 * 提供了 PWA_DISABLED），但那会同时改变其他行为，故未采用。
 * ========================================================================== */

self.addEventListener('install', () => {
    // 跳过等待，立即激活
    self.skipWaiting();
});

self.addEventListener('activate', (event) => {
    event.waitUntil((async () => {
        try {
            // 1) 清空所有缓存（precache + runtime cache 全部）
            const keys = await caches.keys();
            await Promise.all(keys.map((k) => caches.delete(k)));
            console.log('[kill-sw] cleared caches:', keys.join(', ') || '(none)');
        } catch (e) {
            console.warn('[kill-sw] clear caches failed', e);
        }

        try {
            // 2) 注销自己，让页面回到无 SW 状态
            await self.registration.unregister();
            console.log('[kill-sw] unregistered');
        } catch (e) {
            console.warn('[kill-sw] unregister failed', e);
        }

        try {
            // 3) 让所有受控页面重新加载，拿到网络上的新 index.html
            const clients = await self.clients.matchAll({ type: 'window' });
            clients.forEach((c) => {
                if ('navigate' in c) c.navigate(c.url).catch(() => {});
            });
        } catch (e) {
            console.warn('[kill-sw] reload clients failed', e);
        }
    })());
});

// 不注册任何 fetch 处理：本 SW 不该拦截请求。
