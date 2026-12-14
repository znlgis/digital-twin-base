<template>
  <!-- 门户首页：解释这个站能做什么，卡片直达四个使用功能 -->
  <div class="portal-main--scroll home">
    <section class="home__hero">
      <div class="home__hero-text">
        <h1>数字孪生底座 · 空间数据服务门户</h1>
        <p>
          这里提供全市基础地理、影像与三维场景的浏览查询服务——
          看地图、查地名、看三维，不需要任何管理操作。
        </p>
        <div class="home__hero-actions">
          <el-button type="primary" size="large" @click="go('/map')">
            <el-icon><map-location /></el-icon> 进入地图
          </el-button>
          <el-button size="large" @click="go('/search')">
            <el-icon><search /></el-icon> 空间检索
          </el-button>
        </div>
      </div>
      <div class="home__hero-meta">
        <div class="home__hero-meta-item">
          <span class="home__hero-meta-label">登录用户</span>
          <span class="home__hero-meta-value">{{ displayName }}</span>
        </div>
        <div class="home__hero-meta-item">
          <span class="home__hero-meta-label">可用图层</span>
          <span class="home__hero-meta-value">{{ layerCount }}</span>
        </div>
      </div>
    </section>

    <section class="home__cards">
      <div v-for="card in cards" :key="card.path" class="portal-card home__card" @click="go(card.path)">
        <div class="home__card-icon" :style="{ background: card.bg }">
          <el-icon :size="22"><component :is="card.icon" /></el-icon>
        </div>
        <div class="home__card-body">
          <h3>{{ card.title }}</h3>
          <p>{{ card.desc }}</p>
        </div>
        <el-icon class="home__card-arrow"><arrow-right /></el-icon>
      </div>
    </section>

    <!--
      协同房间入口：工作台的路由需要 roomNo，门户没有「房间列表」页面，
      若不在首页给出入口，用户只能靠管理端跳转或手输地址进入。
      取不到数据（无权限/未登录）时整块隐藏，首页其余内容不受影响。
    -->
    <section v-if="rooms.length" class="home__rooms">
      <h3>我的协同房间</h3>
      <div class="home__room-list">
        <div v-for="room in rooms" :key="room.roomNo" class="home__room" @click="enterRoom(room)">
          <div class="home__room-main">
            <span class="home__room-name">{{ room.eventName }}</span>
            <el-tag size="small" :type="room.status === 'OPEN' ? 'success' : 'info'">
              {{ room.statusLabel || room.status }}
            </el-tag>
          </div>
          <div class="home__room-meta">
            <span>{{ room.roomNo }}</span>
            <span>到期 {{ room.expireAt || '—' }}</span>
          </div>
        </div>
      </div>
    </section>

    <section class="home__tips">
      <h3>使用说明</h3>
      <ul>
        <li>地图页左侧是二三维统一图层树：只有一张底图默认显示，其余图层勾选后才上图；可多选批量显示，也可拖拽调整图层顺序。</li>
        <li>空间检索支持地名、模糊、系统数据、范围、缓冲五类查询，结果可定位到地图。</li>
        <li>只能看到被授权使用的图层；如需开通更多图层，请联系系统管理员。</li>
      </ul>
    </section>
  </div>
</template>

<script setup name="PortalHome">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { MapLocation, Search, ArrowRight, Aim } from '@element-plus/icons-vue'
import useUserStore from '@/store/modules/user'
import { listLayer } from '@/api/gis/layer'
import { listMyRoom } from '@/api/emg/room'

const router = useRouter()
const userStore = useUserStore()
const layerCount = ref(0)
/** 我参与的协同房间（取不到则不显示入口，不阻断首页） */
const rooms = ref([])

const displayName = computed(() => userStore.nickName || userStore.name || '用户')

const cards = [
  { path: '/map', title: '地图（二三维一体）', desc: '同一张图里浏览二维图层与三维场景，右上角切换平面/三维', icon: MapLocation, bg: 'linear-gradient(135deg,#1b6eff,#2fb8ff)' },
  { path: '/search', title: '空间检索', desc: '地名、模糊、系统数据、范围与缓冲区检索，结果可定位', icon: Search, bg: 'linear-gradient(135deg,#0f9b8e,#37d0b8)' },
  { path: '/profile', title: '个人中心', desc: '查看账号信息、修改登录密码', icon: Aim, bg: 'linear-gradient(135deg,#f2994a,#f7b267)' }
]

/**
 * 跳转。
 *
 * @param {string} path 路径
 */
function go(path) {
  router.push(path)
}

/**
 * 进入协同标绘工作台。
 *
 * @param {object} room 房间摘要
 */
function enterRoom(room) {
  if (!room || !room.roomNo) return
  router.push('/emg/room/' + encodeURIComponent(room.roomNo))
}

onMounted(async () => {
  try {
    const res = await listLayer({})
    layerCount.value = (res.data || []).length
  } catch (e) {
    layerCount.value = 0
  }
  try {
    const res = await listMyRoom({ pageNum: 1, pageSize: 6, status: 'OPEN' })
    rooms.value = res.data?.rows || res.data || []
  } catch (e) {
    // 门户角色可能没有 emg:room:list：隐藏入口即可
    rooms.value = []
  }
})
</script>

<style lang="scss" scoped>
.home {
  max-width: 1180px;
  margin: 0 auto;
}

.home__hero {
  display: flex;
  gap: 24px;
  justify-content: space-between;
  align-items: stretch;
  padding: 30px 32px;
  border-radius: 14px;
  background: linear-gradient(120deg, #0f3a7a, #1b6eff 55%, #2fb8ff);
  color: #fff;
  box-shadow: 0 10px 30px rgba(15, 58, 122, 0.22);

  @media (max-width: 900px) {
    flex-direction: column;
  }
}

.home__hero-text {
  max-width: 620px;

  h1 {
    margin: 0 0 12px;
    font-size: 26px;
    font-weight: 600;
  }

  p {
    margin: 0 0 20px;
    line-height: 1.8;
    color: rgba(255, 255, 255, 0.86);
    font-size: 14px;
  }
}

.home__hero-actions {
  display: flex;
  gap: 12px;
}

.home__hero-meta {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 170px;
}

.home__hero-meta-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.14);
}

.home__hero-meta-label {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.7);
}

.home__hero-meta-value {
  font-size: 20px;
  font-weight: 600;
}

.home__cards {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
  margin: 20px 0;

  @media (max-width: 1080px) {
    grid-template-columns: repeat(2, 1fr);
  }
}

.home__rooms {
  margin: 4px 0 18px;

  h3 {
    margin: 0 0 10px;
    font-size: 15px;
  }
}

.home__room-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 12px;
}

.home__room {
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid var(--el-border-color-lighter);
  cursor: pointer;
  transition: box-shadow 0.15s ease;

  &:hover {
    box-shadow: 0 6px 18px rgba(15, 34, 64, 0.1);
  }
}

.home__room-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}

.home__room-name {
  font-size: 14px;
  font-weight: 600;
}

.home__room-meta {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--portal-text-secondary);
}

.home__card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 18px;
  cursor: pointer;
  transition: transform 0.15s ease, box-shadow 0.15s ease;

  &:hover {
    transform: translateY(-2px);
    box-shadow: 0 8px 22px rgba(15, 34, 64, 0.1);
  }

  h3 {
    margin: 0 0 6px;
    font-size: 15px;
  }

  p {
    margin: 0;
    font-size: 12px;
    line-height: 1.6;
    color: var(--portal-text-secondary);
  }
}

.home__card-icon {
  flex: 0 0 40px;
  width: 40px;
  height: 40px;
  border-radius: 10px;
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
}

.home__card-body {
  flex: 1;
  min-width: 0;
}

.home__card-arrow {
  color: #b7c2d0;
}

.home__tips {
  padding: 18px 22px;
  border-radius: 12px;
  background: #fff;
  border: 1px solid var(--portal-border);

  h3 {
    margin: 0 0 10px;
    font-size: 15px;
  }

  ul {
    margin: 0;
    padding-left: 20px;
    color: var(--portal-text-secondary);
    font-size: 13px;
    line-height: 2;
  }
}
</style>