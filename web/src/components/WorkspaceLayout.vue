<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { navigation } from '../domain/access'
import { useSession } from '../stores/session'
import { api } from '../api'
import type { Actor } from '../types/api'

const props = withDefaults(
  defineProps<{
    actor: Actor | null
    activePath?: string
    mapLink?: (path: string) => string
    accountAction?: string
    profileEditable?: boolean
  }>(),
  { accountAction: '退出', profileEditable: true },
)
defineEmits<{ accountAction: [] }>()
const route = useRoute()
const session = useSession()
const menuOpen = ref(false)
const menu = computed(() =>
  navigation.filter((item) => item.visible(props.actor)),
)
const link = (path: string) => (props.mapLink ? props.mapLink(path) : path)
const active = (path: string) =>
  (props.activePath ?? route.path).startsWith(path)

const renameOpen = ref(false)
const renameValue = ref('')
const renameError = ref('')
const renaming = ref(false)
function openRename() {
  renameValue.value = props.actor?.displayName ?? ''
  renameError.value = ''
  renameOpen.value = true
}
const pwdOpen = ref(false)
const curPwd = ref('')
const newPwd = ref('')
const confirmPwd = ref('')
const pwdError = ref('')
const pwdDone = ref(false)
const savingPwd = ref(false)
function openPwd() {
  curPwd.value = ''
  newPwd.value = ''
  confirmPwd.value = ''
  pwdError.value = ''
  pwdDone.value = false
  pwdOpen.value = true
}
async function savePwd() {
  if (!curPwd.value) {
    pwdError.value = '请输入当前密码'
    return
  }
  if (newPwd.value.length < 8) {
    pwdError.value = '新密码至少 8 个字符'
    return
  }
  if (newPwd.value !== confirmPwd.value) {
    pwdError.value = '两次输入的新密码不一致'
    return
  }
  savingPwd.value = true
  pwdError.value = ''
  try {
    await api.changePassword(curPwd.value, newPwd.value).run()
    pwdDone.value = true
    curPwd.value = ''
    newPwd.value = ''
    confirmPwd.value = ''
  } catch (e) {
    pwdError.value = e instanceof Error ? e.message : '修改失败，请稍后重试'
  } finally {
    savingPwd.value = false
  }
}
async function saveRename() {
  const name = renameValue.value.trim()
  if (!name) {
    renameError.value = '显示名不能为空'
    return
  }
  renaming.value = true
  renameError.value = ''
  try {
    await api.updateProfile(name).run()
    await session.restore()
    renameOpen.value = false
  } catch (e) {
    renameError.value =
      e instanceof Error ? e.message : '修改失败，请稍后重试'
  } finally {
    renaming.value = false
  }
}
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar" :class="{ open: menuOpen }">
      <RouterLink class="brand" :to="link('/activities')">
        <span class="brand-mark">校</span
        ><span>校园活动<small>协同与资源调度</small></span>
      </RouterLink>
      <nav aria-label="主导航">
        <template v-for="(item, index) in menu" :key="item.path">
          <p
            v-if="index === 0 || menu[index - 1]?.section !== item.section"
            class="nav-section"
          >
            {{ item.section }}
          </p>
          <RouterLink
            :to="link(item.path)"
            :class="{ 'menu-current': active(item.path) }"
            :aria-current="active(item.path) ? 'page' : undefined"
            @click="menuOpen = false"
            >{{ item.label }}</RouterLink
          >
        </template>
      </nav>
      <p class="sidebar-note">让每一次校园活动<br />安排有序，协作有据。</p>
    </aside>
    <div class="workspace">
      <header class="topbar">
        <el-button
          class="menu-toggle"
          :aria-expanded="menuOpen"
          aria-label="展开或收起导航"
          @click="menuOpen = !menuOpen"
          >菜单</el-button
        >
        <span>校园活动协同平台</span>
        <div class="account">
          <span
            >{{ actor?.displayName }}
            <small>{{
              actor?.identity === 'TEACHER' ? '教师' : '学生'
            }}</small></span
          >
          <el-button
            v-if="profileEditable && actor"
            text
            data-testid="profile-rename"
            @click="openRename"
            >改显示名</el-button
          >
          <el-button
            v-if="profileEditable && actor"
            text
            data-testid="profile-password"
            @click="openPwd"
            >修改密码</el-button
          >
          <el-button text @click="$emit('accountAction')">{{
            accountAction
          }}</el-button>
        </div>
      </header>
      <main id="main" tabindex="-1"><slot /></main>
    </div>
    <el-dialog
      v-model="renameOpen"
      title="修改显示名"
      width="min(460px, 92vw)"
      :close-on-click-modal="false"
    >
      <p class="caption">用户名与身份不能自助修改，只改页面上显示的姓名。</p>
      <label for="profile-display-name">显示名</label>
      <el-input
        id="profile-display-name"
        v-model="renameValue"
        maxlength="50"
        show-word-limit
        data-testid="profile-name-input"
        @keyup.enter="saveRename"
      />
      <p v-if="renameError" class="feedback error" role="alert">
        {{ renameError }}
      </p>
      <template #footer>
        <el-button :disabled="renaming" @click="renameOpen = false"
          >取消</el-button
        ><el-button
          type="primary"
          :loading="renaming"
          data-testid="profile-name-save"
          @click="saveRename"
          >保存</el-button
        >
      </template>
    </el-dialog>
    <el-dialog
      v-model="pwdOpen"
      title="修改密码"
      width="min(460px, 92vw)"
      :close-on-click-modal="false"
    >
      <template v-if="!pwdDone">
        <p class="caption">修改成功后，其他设备上的登录会立即失效。</p>
        <label for="pwd-current">当前密码</label>
        <el-input
          id="pwd-current"
          v-model="curPwd"
          type="password"
          show-password
          autocomplete="current-password"
          data-testid="pwd-current"
        />
        <label for="pwd-new">新密码</label>
        <el-input
          id="pwd-new"
          v-model="newPwd"
          type="password"
          show-password
          autocomplete="new-password"
          data-testid="pwd-new"
        />
        <p class="caption">至少 8 个字符，最多 72 个 UTF-8 字节。</p>
        <label for="pwd-confirm">确认新密码</label>
        <el-input
          id="pwd-confirm"
          v-model="confirmPwd"
          type="password"
          show-password
          autocomplete="new-password"
          data-testid="pwd-confirm"
        />
        <p v-if="pwdError" class="feedback error" role="alert">
          {{ pwdError }}
        </p>
      </template>
      <p v-else class="feedback success" data-testid="pwd-done">
        密码已修改，其他设备的登录已失效。
      </p>
      <template #footer>
        <template v-if="!pwdDone">
          <el-button :disabled="savingPwd" @click="pwdOpen = false"
            >取消</el-button
          ><el-button
            type="primary"
            :loading="savingPwd"
            data-testid="pwd-save"
            @click="savePwd"
            >保存</el-button
          >
        </template>
        <el-button v-else type="primary" @click="pwdOpen = false"
          >完成</el-button
        >
      </template>
    </el-dialog>
  </div>
</template>
