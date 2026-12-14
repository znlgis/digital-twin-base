import { defineStore } from 'pinia'

/**
 * 成员与游标 store。
 *
 * <p>游标不放进房间 store：CURSOR 是高频瞬时消息（每个席位每次移动一条），
 * 与房间生命周期无关；混在一起会让「房间状态变化」也触发游标重绘。</p>
 */
export const useEmgMemberStore = defineStore('emg-member', {
  state: () => ({
    /** 成员数组（E201） */
    members: [],
    /** 在线人数（E206 / ROOM_STATE） */
    onlineCount: 0,
    /** 游标：userId → {x, y, userName, at} */
    cursors: {}
  }),
  getters: {
    onlineMembers: (state) => state.members.filter((m) => m.online),
    offlineMembers: (state) => state.members.filter((m) => !m.online),
    memberByUserId: (state) => (userId) => state.members.find((m) => String(m.userId) === String(userId))
  },
  actions: {
    /** 只更新在线人数（详情接口的 memberCount 或 ROOM_STATE 下发） */
    setOnlineCount(count) {
      const value = Number(count)
      if (Number.isFinite(value)) this.onlineCount = value
    },
    replaceMembers(members) {
      this.members = members || []
      this.onlineCount = this.members.filter((m) => m.online).length
    },
    applyPresence(presence) {
      const data = presence || {}
      if (data.onlineCount != null) this.onlineCount = Number(data.onlineCount)
      const cursors = {}
      for (const cursor of data.cursors || []) {
        if (cursor && cursor.userId != null) {
          cursors[cursor.userId] = {
            x: Number(cursor.x),
            y: Number(cursor.y),
            userName: cursor.userName,
            at: Date.now()
          }
        }
      }
      this.cursors = cursors
    },
    /** 成员加入：追加或更新（同一用户重连时是更新而不是重复行） */
    upsert(member) {
      if (!member || member.userId == null) return
      const index = this.members.findIndex((m) => String(m.userId) === String(member.userId))
      const merged = { ...(index >= 0 ? this.members[index] : {}), ...member }
      if (index >= 0) {
        this.members.splice(index, 1, merged)
      } else {
        this.members.push(merged)
      }
      this.onlineCount = this.members.filter((m) => m.online).length
    },
    /** 成员离开：置离线而不是删除——成员台账包含历史席位，删了会让「谁来过」消失 */
    markLeft(userId, reason) {
      const member = this.members.find((m) => String(m.userId) === String(userId))
      if (member) {
        member.online = false
        member.leaveReason = reason || ''
      }
      delete this.cursors[userId]
      this.onlineCount = this.members.filter((m) => m.online).length
    },
    updatePerm(userId, perm) {
      const member = this.members.find((m) => String(m.userId) === String(userId))
      if (member) member.perm = perm
    },
    setCursor(cursor) {
      if (!cursor || cursor.userId == null) return
      this.cursors[cursor.userId] = {
        x: Number(cursor.x),
        y: Number(cursor.y),
        userName: cursor.userName,
        at: Date.now()
      }
    },
    clearCursor(userId) {
      delete this.cursors[userId]
    },
    reset() {
      this.members = []
      this.onlineCount = 0
      this.cursors = {}
    }
  }
})

export default useEmgMemberStore