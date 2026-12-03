<template>
  <el-card>
    <div class="toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索 deviceId / 名称"
        style="width: 240px"
        clearable
        @keyup.enter="onSearch"
        @clear="onSearch"
      />
      <el-button :icon="Search" @click="onSearch">搜索</el-button>
      <el-button :icon="Refresh" @click="load">刷新</el-button>
    </div>

    <el-table :data="rows" v-loading="loading" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="deviceId" label="设备 ID" min-width="280" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="device-id">{{ row.deviceId }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" label="名称" min-width="140">
        <template #default="{ row }">{{ row.name || '—' }}</template>
      </el-table-column>
      <el-table-column prop="country" label="国家" width="90">
        <template #default="{ row }">{{ row.country || '—' }}</template>
      </el-table-column>
      <el-table-column prop="model" label="型号" min-width="130">
        <template #default="{ row }">{{ row.model || '—' }}</template>
      </el-table-column>
      <el-table-column prop="osVersion" label="系统版本" min-width="150">
        <template #default="{ row }">{{ row.osVersion || '—' }}</template>
      </el-table-column>
      <el-table-column prop="appVersion" label="App 版本" width="100">
        <template #default="{ row }">{{ row.appVersion || '—' }}</template>
      </el-table-column>
      <el-table-column prop="network" label="网络" min-width="130">
        <template #default="{ row }">{{ row.network || '—' }}</template>
      </el-table-column>
      <el-table-column label="位置" width="120">
        <template #default="{ row }">
          <a
            v-if="row.latitude != null && row.longitude != null"
            class="location-link"
            :href="mapUrl(row)"
            target="_blank"
            rel="noopener"
          >
            {{ row.latitude.toFixed(4) }}, {{ row.longitude.toFixed(4) }}
          </a>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column prop="androidId" label="ANDROID_ID" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="device-id">{{ row.androidId || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.online ? 'success' : 'info'">{{ row.online ? '在线' : '离线' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="最后在线" width="170">
        <template #default="{ row }">{{ formatDateTime(row.lastOnlineTime) }}</template>
      </el-table-column>
      <el-table-column label="注册时间" width="170">
        <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="90" fixed="right">
        <template #default="{ row }">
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
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh } from '@element-plus/icons-vue'
import { pageDevices, deleteDevice, type DeviceItem } from '../api/device'
import { formatDateTime } from '../utils/format'

const rows = ref<DeviceItem[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(10)
const keyword = ref('')
const loading = ref(false)

let timer: number | undefined

async function load() {
  loading.value = true
  try {
    const result = await pageDevices({
      page: page.value,
      pageSize: pageSize.value,
      keyword: keyword.value.trim() || undefined,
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

async function onDelete(row: DeviceItem) {
  await ElMessageBox.confirm(
    `确定要删除设备「${row.name || row.deviceId}」吗？删除后其在线连接将立即断开。`,
    '删除设备',
    { type: 'warning' },
  )
  await deleteDevice(row.id)
  ElMessage.success('删除成功')
  load()
}

function mapUrl(row: DeviceItem) {
  return `https://uri.amap.com/marker?position=${row.longitude},${row.latitude}`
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
}
.device-id {
  font-family: monospace;
  font-size: 13px;
}
.location-link {
  color: var(--el-color-primary);
  text-decoration: none;
}
.location-link:hover {
  text-decoration: underline;
}
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
