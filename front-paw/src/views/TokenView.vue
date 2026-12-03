<template>
  <el-card>
    <div class="toolbar">
      <el-select v-model="statusFilter" clearable placeholder="状态(全部)" style="width: 140px" @change="onSearch">
        <el-option label="启用" :value="1" />
        <el-option label="禁用" :value="0" />
      </el-select>
      <el-button :icon="Refresh" @click="load">刷新</el-button>
      <div class="spacer" />
      <el-button type="primary" :icon="Plus" @click="createDialog = true">新建令牌</el-button>
    </div>

    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="name" label="备注" min-width="120" show-overflow-tooltip>
        <template #default="{ row }">{{ row.name || '—' }}</template>
      </el-table-column>
      <el-table-column label="令牌" min-width="300">
        <template #default="{ row }">
          <span class="token-text">{{ row.token }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'danger'">{{ row.status === 1 ? '启用' : '禁用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="在线设备" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <template v-if="row.onlineDeviceId">
            <el-tag type="success" size="small" effect="plain">在线</el-tag>
            <span class="online-device">{{ row.onlineDeviceName || row.onlineDeviceId }}</span>
          </template>
          <template v-else>
            <span class="offline">离线</span>
          </template>
        </template>
      </el-table-column>
      <el-table-column label="最后在线" width="170">
        <template #default="{ row }">{{ formatDateTime(row.lastOnlineTime) }}</template>
      </el-table-column>
      <el-table-column label="创建时间" width="170">
        <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="copyRowToken(row.token)">复制</el-button>
          <el-button
            v-if="row.status === 1"
            link
            type="warning"
            @click="onToggleStatus(row, 0)"
          >禁用</el-button>
          <el-button v-else link type="success" @click="onToggleStatus(row, 1)">启用</el-button>
          <el-button link type="danger" @click="onDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      class="pager"
      layout="total, prev, pager, next, sizes"
      :total="total"
      :current-page="page"
      :page-size="pageSize"
      :page-sizes="[10, 20, 50]"
      @current-change="onPageChange"
      @size-change="onSizeChange"
    />
  </el-card>

  <el-dialog v-model="createDialog" title="新建令牌" width="440px" @closed="createForm.name = ''">
    <el-form @submit.prevent="onCreate">
      <el-form-item label="备注">
        <el-input v-model="createForm.name" placeholder="选填，如：我的手机" maxlength="64" />
      </el-form-item>
      <el-button type="primary" :loading="creating" native-type="submit" style="width: 100%">
        生成
      </el-button>
    </el-form>
  </el-dialog>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Plus } from '@element-plus/icons-vue'
import { pageTokens, createToken, updateTokenStatus, deleteToken, type TokenItem } from '../api/token'
import { formatDateTime } from '../utils/format'

const rows = ref<TokenItem[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(10)
const statusFilter = ref<number | undefined>(undefined)
const loading = ref(false)

const createDialog = ref(false)
const creating = ref(false)
const createForm = reactive({ name: '' })

let timer: number | undefined

async function load() {
  loading.value = true
  try {
    const result = await pageTokens({
      page: page.value,
      pageSize: pageSize.value,
      status: statusFilter.value,
    })
    rows.value = result.list
    total.value = result.total
  } finally {
    loading.value = false
  }
}

function onSearch() {
  page.value = 1
  load()
}

function onPageChange(next: number) {
  page.value = next
  load()
}

function onSizeChange(size: number) {
  pageSize.value = size
  page.value = 1
  load()
}

async function onCreate() {
  creating.value = true
  try {
    await createToken(createForm.name.trim() || undefined)
    createDialog.value = false
    ElMessage.success('令牌已生成，可在列表中复制')
    await load()
  } finally {
    creating.value = false
  }
}

async function copyRowToken(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制到剪贴板')
  } catch {
    ElMessage.warning('复制失败，请手动选择复制')
  }
}

async function onToggleStatus(row: TokenItem, status: number) {
  const action = status === 0 ? '禁用' : '启用'
  await ElMessageBox.confirm(`确定要${action}令牌「${row.name || row.token}」吗？`, `${action}令牌`, {
    type: 'warning',
  })
  await updateTokenStatus(row.id, status)
  ElMessage.success(`${action}成功`)
  load()
}

async function onDelete(row: TokenItem) {
  await ElMessageBox.confirm(
    `确定要删除令牌「${row.name || row.token}」吗？删除后使用该令牌的设备将立即断开。`,
    '删除令牌',
    { type: 'warning' },
  )
  await deleteToken(row.id)
  ElMessage.success('删除成功')
  load()
}

onMounted(() => {
  load()
  timer = window.setInterval(load, 10000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
  align-items: center;
}
.spacer {
  flex: 1;
}
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
.online-device {
  margin-left: 6px;
  font-family: monospace;
}
.offline {
  color: #999;
}
.token-text {
  font-family: monospace;
  font-size: 13px;
  user-select: all;
}
</style>
