<template>
  <div class="wecom">
    <el-tabs v-model="activeTab">
      <!-- 发送 -->
      <el-tab-pane label="发送消息" name="send">
        <el-card class="send-card">
          <el-form :model="sendForm" label-width="90px">
            <el-form-item label="设备">
              <div class="device-row">
                <el-select
                  v-model="sendForm.deviceId"
                  placeholder="选择在线设备"
                  :loading="devicesLoading"
                >
                  <el-option
                    v-for="device in onlineDevices"
                    :key="device.deviceId"
                    :value="device.deviceId"
                    :label="`${device.name || device.deviceId}${device.model ? ' (' + device.model + ')' : ''} · ${device.deviceId.slice(0, 8)}`"
                  />
                </el-select>
                <el-tag v-if="!devicesLoading && onlineDevices.length === 0" type="warning">暂无在线设备</el-tag>
              </div>
            </el-form-item>
            <el-form-item label="收件对象">
              <el-input v-model="sendForm.receiver" placeholder="联系人备注名 / 群名(精确匹配)" />
            </el-form-item>
            <el-form-item label="对象类型">
              <el-radio-group v-model="sendForm.receiverType">
                <el-radio value="contact">联系人</el-radio>
                <el-radio value="group">客户群</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="内容">
              <el-input v-model="sendForm.content" type="textarea" :rows="3" placeholder="消息正文" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="sending" @click="send">发送</el-button>
              <span class="hint">任务进入设备队列串行执行; UNVERIFIED 需人工看截图裁决, 禁止盲目重发</span>
            </el-form-item>
          </el-form>
        </el-card>
      </el-tab-pane>

      <!-- 任务 -->
      <el-tab-pane label="任务记录" name="tasks">
        <div class="toolbar">
          <el-select v-model="taskFilter.status" placeholder="状态" clearable style="width: 140px">
            <el-option v-for="s in STATUS_OPTIONS" :key="s" :label="s" :value="s" />
          </el-select>
          <el-select v-model="taskFilter.opType" placeholder="操作类型" clearable style="width: 140px">
            <el-option label="send_text" value="send_text" />
            <el-option label="chat_read" value="chat_read" />
            <el-option label="scan_unread" value="scan_unread" />
          </el-select>
          <el-input v-model="taskFilter.deviceId" placeholder="设备ID" clearable style="width: 180px" />
          <el-button @click="loadTasks()">刷新</el-button>
        </div>
        <el-table :data="tasks" v-loading="tasksLoading" size="small">
          <el-table-column prop="taskId" label="任务ID" width="140" show-overflow-tooltip />
          <el-table-column prop="opType" label="类型" width="100" />
          <el-table-column prop="receiver" label="收件对象" min-width="110" show-overflow-tooltip />
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              <el-tag :type="statusTagType(row.status)" size="small">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="error" label="错误" min-width="130" show-overflow-tooltip />
          <el-table-column label="截图" width="72">
            <template #default="{ row }">
              <el-button v-if="row.screenshot" link type="primary" @click="previewShot(row)">查看</el-button>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="创建时间" width="160" />
          <el-table-column label="操作" width="190" fixed="right">
            <template #default="{ row }">
              <el-button
                v-if="row.status === 'NOT_SENT' || row.status === 'UNVERIFIED'"
                link type="warning" size="small" @click="retry(row)"
              >重试</el-button>
              <el-button
                v-if="row.status === 'UNVERIFIED'"
                link type="success" size="small" @click="markSent(row)"
              >确认已发出</el-button>
              <el-button
                v-if="row.opType === 'chat_read'"
                link type="primary" size="small" @click="readAgain(row)"
              >再读一次</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-model:current-page="taskPage"
          :page-size="20"
          :total="taskTotal"
          layout="prev, pager, next, total"
          @current-change="loadTasks"
          class="pager"
        />
      </el-tab-pane>

      <!-- 收件箱 -->
      <el-tab-pane label="收件箱" name="inbox">
        <div class="toolbar">
          <el-input v-model="inboxFilter.deviceId" placeholder="设备ID" clearable style="width: 180px" />
          <el-input v-model="inboxFilter.conversation" placeholder="会话对象" clearable style="width: 180px" />
          <el-select v-model="inboxFilter.source" placeholder="来源" clearable style="width: 140px">
            <el-option label="db(精确)" value="db" />
            <el-option label="chat_read" value="chat_read" />
            <el-option label="scan" value="scan" />
          </el-select>
          <el-button @click="loadInbox()">刷新</el-button>
        </div>
        <el-table :data="inbox" v-loading="inboxLoading" size="small">
          <el-table-column prop="createTime" label="入库时间" width="160" />
          <el-table-column label="方向" width="70">
            <template #default="{ row }">
              <el-tag :type="row.direction === 'in' ? 'info' : 'success'" size="small">
                {{ row.direction === 'in' ? '收' : '发' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="conversation" label="会话" min-width="110" show-overflow-tooltip />
          <el-table-column prop="sender" label="发送者" width="110" show-overflow-tooltip />
          <el-table-column prop="content" label="内容" min-width="240" show-overflow-tooltip />
          <el-table-column prop="msgType" label="类型" width="70" />
          <el-table-column label="附件" width="110">
            <template #default="{ row }">
              <el-button
                v-if="row.mediaPath"
                link type="primary" size="small"
                @click="previewMedia(row)"
              >查看</el-button>
              <el-button
                v-else-if="row.msgType === 'media' && row.rid"
                link type="warning" size="small" :loading="mediaFetchingId === row.id"
                @click="pullMedia(row)"
              >拉取</el-button>
              <span v-else-if="row.msgType === 'media'" class="hint">未缓存</span>
            </template>
          </el-table-column>
          <el-table-column prop="sentAt" label="气泡时间" width="160" />
          <el-table-column prop="source" label="来源" width="90" />
        </el-table>
        <el-pagination
          v-model:current-page="inboxPage"
          :page-size="50"
          :total="inboxTotal"
          layout="prev, pager, next, total"
          @current-change="loadInbox"
          class="pager"
        />
      </el-tab-pane>

      <!-- 数据同步 -->
      <el-tab-pane label="数据同步" name="dbsync">
        <el-card class="send-card">
          <el-form label-width="90px">
            <el-form-item label="设备">
              <div class="device-row">
                <el-select
                  v-model="dbsyncDeviceId"
                  placeholder="选择在线设备"
                  :loading="devicesLoading"
                >
                  <el-option
                    v-for="device in onlineDevices"
                    :key="device.deviceId"
                    :value="device.deviceId"
                    :label="`${device.name || device.deviceId}${device.model ? ' (' + device.model + ')' : ''} · ${device.deviceId.slice(0, 8)}`"
                  />
                </el-select>
                <el-tag v-if="!devicesLoading && onlineDevices.length === 0" type="warning">暂无在线设备</el-tag>
              </div>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="dbSyncing" :disabled="!dbsyncDeviceId" @click="syncDb(false)">增量同步</el-button>
              <el-button :loading="dbSyncing" :disabled="!dbsyncDeviceId" @click="syncDb(true)">全量重拉</el-button>
              <el-button :disabled="!dbsyncDeviceId" @click="loadContacts()">刷新联系人</el-button>
              <span class="hint">增量秒级(key 缓存命中); 全量忽略水位并重扫未登录账号的库(约 2-3 分钟)。服务端默认每 5 分钟自动增量</span>
            </el-form-item>
          </el-form>
        </el-card>
        <el-table :data="contacts" v-loading="contactsLoading" size="small">
          <el-table-column label="头像" width="64">
            <template #default="{ row }">
              <el-avatar v-if="row.avatar" :src="row.avatar" :size="32" />
              <el-avatar v-else :size="32">{{ (row.name || '?').slice(0, 1) }}</el-avatar>
            </template>
          </el-table-column>
          <el-table-column prop="name" label="名称" min-width="140" show-overflow-tooltip />
          <el-table-column prop="unionid" label="unionid" min-width="220" show-overflow-tooltip />
          <el-table-column prop="profile" label="profile" width="200" show-overflow-tooltip />
          <el-table-column prop="source" label="提取方式" width="90" />
        </el-table>
      </el-tab-pane>

      <!-- 账号 -->
      <el-tab-pane label="账号" name="accounts">
        <div class="toolbar">
          <span class="hint">设备-账号绑定; banned 由企微风控弹窗自动触发</span>
        </div>
        <el-table :data="accounts" v-loading="accountsLoading" size="small">
          <el-table-column prop="deviceId" label="设备" min-width="150" show-overflow-tooltip />
          <el-table-column prop="accountName" label="账号" min-width="120" />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag :type="row.status === 'normal' ? 'success' : row.status === 'paused' ? 'warning' : 'danger'" size="small">
                {{ row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="lastSendTime" label="最近发送" width="160" />
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.status === 'normal'" link type="warning" size="small" @click="act(row, 'pause')">暂停</el-button>
              <el-button v-if="row.status !== 'normal'" link type="success" size="small" @click="act(row, 'resume')">恢复</el-button>
              <el-button v-if="row.status !== 'banned'" link type="danger" size="small" @click="act(row, 'ban')">封禁</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="shotVisible" title="执行截图" width="420">
      <img v-if="shotUrl" :src="shotUrl" style="width: 100%" alt="任务截图" />
    </el-dialog>

    <el-dialog v-model="mediaVisible" title="媒体预览" width="520">
      <img v-if="mediaUrl && mediaIsImage" :src="mediaUrl" style="width: 100%" alt="媒体" />
      <div v-else-if="mediaUrl" class="hint">
        该媒体类型不支持内联预览,
        <a :href="mediaUrl" target="_blank" rel="noopener">点击下载</a>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  pageTasks, retryTask, markTaskSent, triggerRead, pageInbox, pageAccounts,
  accountAction, submitMessage, triggerDbSync, listContacts, fetchMedia,
  type WecomTaskItem, type WecomMessageItem, type WecomAccountItem, type WecomContactItem,
} from '../api/wecom'
import { pageDevices, type DeviceItem } from '../api/device'

const STATUS_OPTIONS = ['QUEUED', 'DISPATCHED', 'SENT', 'NOT_SENT', 'UNVERIFIED', 'REJECTED']

const activeTab = ref('send')
const sending = ref(false)
const sendForm = reactive({ deviceId: '', receiver: '', receiverType: 'contact', content: '' })
const onlineDevices = ref<DeviceItem[]>([])
const devicesLoading = ref(false)

const tasks = ref<WecomTaskItem[]>([])
const tasksLoading = ref(false)
const taskPage = ref(1)
const taskTotal = ref(0)
const taskFilter = reactive({ deviceId: '', status: '', opType: '' })

const inbox = ref<WecomMessageItem[]>([])
const inboxLoading = ref(false)
const inboxPage = ref(1)
const inboxTotal = ref(0)
const inboxFilter = reactive({ deviceId: '', conversation: '', source: '' })

const dbsyncDeviceId = ref('')
const dbSyncing = ref(false)
const contacts = ref<WecomContactItem[]>([])
const contactsLoading = ref(false)

const accounts = ref<WecomAccountItem[]>([])
const accountsLoading = ref(false)

const shotVisible = ref(false)
const shotUrl = ref('')

const mediaVisible = ref(false)
const mediaUrl = ref('')
const mediaIsImage = ref(false)
const mediaFetchingId = ref<number | null>(null)

let pollTimer: number | undefined

async function send() {
  if (!sendForm.deviceId || !sendForm.receiver || !sendForm.content) {
    ElMessage.warning('请填写设备/收件对象/内容')
    return
  }
  sending.value = true
  try {
    await submitMessage({ ...sendForm })
    ElMessage.success('已入队')
    sendForm.content = ''
    activeTab.value = 'tasks'
    await loadTasks()
  } finally {
    sending.value = false
  }
}

async function loadDevices() {
  devicesLoading.value = true
  try {
    const data = await pageDevices({ page: 1, pageSize: 100 })
    onlineDevices.value = data.list.filter((d) => d.online)
    // 选中设备已下线 → 清空; 未选择 → 自动选中第一台在线设备
    if (sendForm.deviceId && !onlineDevices.value.some((d) => d.deviceId === sendForm.deviceId)) {
      sendForm.deviceId = ''
    }
    if (!sendForm.deviceId && onlineDevices.value.length > 0) {
      sendForm.deviceId = onlineDevices.value[0].deviceId
    }
    if (dbsyncDeviceId.value && !onlineDevices.value.some((d) => d.deviceId === dbsyncDeviceId.value)) {
      dbsyncDeviceId.value = ''
    }
    if (!dbsyncDeviceId.value && onlineDevices.value.length > 0) {
      dbsyncDeviceId.value = onlineDevices.value[0].deviceId
    }
  } finally {
    devicesLoading.value = false
  }
}

async function syncDb(full: boolean) {
  if (!dbsyncDeviceId.value) return
  if (full) {
    await ElMessageBox.confirm(
      '全量重拉会忽略增量水位并重扫未登录账号的数据库(约 2-3 分钟), 确认继续?',
      '全量同步',
      { type: 'warning' },
    )
  }
  dbSyncing.value = true
  try {
    const data = await triggerDbSync(dbsyncDeviceId.value, full)
    ElMessage.success(`已提交同步 ${data.syncId}, 设备端异步执行, 完成后收件箱/联系人自动更新`)
  } finally {
    dbSyncing.value = false
  }
}

async function loadContacts() {
  if (!dbsyncDeviceId.value) return
  contactsLoading.value = true
  try {
    contacts.value = await listContacts(dbsyncDeviceId.value)
  } finally {
    contactsLoading.value = false
  }
}

async function loadTasks(page = 1) {
  tasksLoading.value = true
  taskPage.value = page
  try {
    const data = await pageTasks({
      page, pageSize: 20,
      deviceId: taskFilter.deviceId || undefined,
      status: taskFilter.status || undefined,
      opType: taskFilter.opType || undefined,
    })
    tasks.value = data.list
    taskTotal.value = data.total
  } finally {
    tasksLoading.value = false
  }
}

async function loadInbox(page = 1) {
  inboxLoading.value = true
  inboxPage.value = page
  try {
    const data = await pageInbox({
      page, pageSize: 50,
      deviceId: inboxFilter.deviceId || undefined,
      conversation: inboxFilter.conversation || undefined,
      source: inboxFilter.source || undefined,
    })
    inbox.value = data.list
    inboxTotal.value = data.total
  } finally {
    inboxLoading.value = false
  }
}

async function loadAccounts() {
  accountsLoading.value = true
  try {
    const data = await pageAccounts({ page: 1, pageSize: 100 })
    accounts.value = data.list
  } finally {
    accountsLoading.value = false
  }
}

async function retry(row: WecomTaskItem) {
  await retryTask(row.taskId)
  ElMessage.success('已重新入队')
  loadTasks(taskPage.value)
}

async function markSent(row: WecomTaskItem) {
  await ElMessageBox.confirm(
    `确认该消息已实际发出? (任务 ${row.taskId}) — 确认后无法撤回`,
    '人工裁决',
    { type: 'warning' },
  )
  await markTaskSent(row.taskId)
  ElMessage.success('已标记 SENT')
  loadTasks(taskPage.value)
}

async function readAgain(row: WecomTaskItem) {
  await triggerRead(row.taskId)
  ElMessage.success('已提交重新读取')
  loadTasks(taskPage.value)
}

async function act(row: WecomAccountItem, action: 'pause' | 'resume' | 'ban') {
  await accountAction(row.id, action)
  loadAccounts()
}

function previewShot(row: WecomTaskItem) {
  shotUrl.value = `/api/admin/wecom/screenshots/${row.screenshot}`
  shotVisible.value = true
}

function previewMedia(row: WecomMessageItem) {
  if (!row.mediaPath) return
  mediaUrl.value = `/api/admin/wecom/media/${row.mediaPath}`
  mediaIsImage.value = /\.(png|jpe?g|gif)$/i.test(row.mediaPath)
  mediaVisible.value = true
}

async function pullMedia(row: WecomMessageItem) {
  if (!row.rid) return
  mediaFetchingId.value = row.id
  try {
    await fetchMedia(row.deviceId, row.rid)
    ElMessage.success('已提交拉取, 设备端执行中(缓存命中秒级), 稍后自动刷新')
  } finally {
    mediaFetchingId.value = null
  }
}

function statusTagType(status: string) {
  switch (status) {
    case 'SENT': return 'success'
    case 'NOT_SENT': return 'danger'
    case 'UNVERIFIED': return 'warning'
    case 'REJECTED': return 'info'
    case 'DISPATCHED': return 'primary'
    default: return 'info'
  }
}

onMounted(() => {
  loadDevices()
  loadTasks()
  loadInbox()
  loadAccounts()
  // 任务状态轮询: UNVERIFIED/SENT 变化实时可见, 设备在线状态同步刷新
  pollTimer = window.setInterval(() => {
    loadDevices()
    loadTasks(taskPage.value)
    if (activeTab.value === 'inbox') loadInbox(inboxPage.value)
    if (activeTab.value === 'dbsync') loadContacts()
  }, 5000)
})

// 切到数据同步 tab 时首次加载联系人
watch(activeTab, (tab) => {
  if (tab === 'dbsync' && contacts.value.length === 0) {
    loadContacts()
  }
})

onBeforeUnmount(() => {
  if (pollTimer) window.clearInterval(pollTimer)
})
</script>

<style scoped>
.wecom {
  padding: 16px;
}
.send-card {
  max-width: 560px;
}
.device-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}
.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 12px;
}
.hint {
  margin-left: 12px;
  color: #999;
  font-size: 12px;
}
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
</style>
