<template>
  <el-card>
    <div class="toolbar">
      <span class="label">目标设备</span>
      <el-select
        v-model="deviceId"
        placeholder="选择在线设备"
        style="width: 320px"
        :loading="devicesLoading"
        @change="onDeviceChange"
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

    <el-row :gutter="16" class="body">
      <el-col :span="7">
        <el-card shadow="never" class="catalog">
          <el-scrollbar>
            <el-collapse v-model="openedGroups">
              <el-collapse-item v-for="group in API_GROUPS" :key="group.name" :title="group.name" :name="group.name">
                <div
                  v-for="api in group.apis"
                  :key="api.method"
                  class="api-item"
                  :class="{ active: selected?.method === api.method }"
                  @click="selectApi(api)"
                >
                  <div class="api-method">{{ api.method }}</div>
                  <div class="api-title">{{ api.title }}</div>
                </div>
              </el-collapse-item>
            </el-collapse>
          </el-scrollbar>
        </el-card>
      </el-col>

      <el-col :span="17">
        <el-card shadow="never" class="detail">
          <template v-if="selected">
            <div class="detail-header">
              <span class="method">{{ selected.method }}</span>
              <span class="title">{{ selected.title }}</span>
            </div>
            <div class="desc">{{ selected.description }}</div>

            <el-form v-if="selected.params.length" label-width="120px" class="params">
              <el-form-item
                v-for="param in selected.params"
                :key="param.name"
                :label="param.label"
                :required="param.required"
              >
                <el-switch v-if="param.type === 'boolean'" v-model="formValues[param.name]" />
                <el-input-number
                  v-else-if="param.type === 'number'"
                  v-model="formValues[param.name]"
                  :placeholder="param.placeholder"
                  controls-position="right"
                  style="width: 220px"
                />
                <el-input
                  v-else
                  v-model="formValues[param.name]"
                  :placeholder="param.placeholder"
                  :type="param.name === 'message' || param.name === 'data' ? 'textarea' : 'text'"
                  style="max-width: 420px"
                />
                <div v-if="param.hint" class="hint">{{ param.hint }}</div>
                <div v-if="param.base64" class="hint">输入明文，发送时自动转 base64</div>
              </el-form-item>
            </el-form>
            <el-alert v-else title="该接口无参数" type="info" :closable="false" class="no-params" />

            <div class="actions">
              <el-button type="primary" :loading="sending" :disabled="!deviceId" @click="send">
                发送请求
              </el-button>
              <span v-if="!deviceId" class="hint">请先选择在线设备</span>
            </div>

            <el-divider v-if="response || errorMessage" />

            <div v-if="errorMessage" class="error">{{ errorMessage }}</div>
            <template v-else-if="response">
              <div class="response-header">
                <el-tag :type="response.status === 'success' ? 'success' : 'danger'">
                  {{ response.status }}
                </el-tag>
                <span v-if="elapsed != null" class="elapsed">耗时 {{ elapsed }}ms</span>
                <el-button link type="primary" size="small" @click="copyResponse">复制响应</el-button>
              </div>
              <img v-if="imageSrc" :src="imageSrc" class="screenshot" alt="设备截屏" />
              <el-alert
                v-if="response.status === 'error'"
                :title="response.error || '未知错误'"
                type="error"
                :closable="false"
                class="error-body"
              />
              <pre v-if="resultText" class="response-json">{{ resultText }}</pre>
            </template>
          </template>
          <el-empty v-else description="从左侧选择要调试的接口" />
        </el-card>
      </el-col>
    </el-row>
  </el-card>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { API_GROUPS, utf8ToBase64, type ApiDef } from './api-catalog'
import { pageDevices, type DeviceItem } from '../api/device'
import { callRpc, type RpcResponse } from '../api/rpc'

const onlineDevices = ref<DeviceItem[]>([])
const devicesLoading = ref(false)
const deviceId = ref('')

const openedGroups = ref<string[]>([])
const selected = ref<ApiDef | null>(null)
const formValues = reactive<Record<string, string | number | boolean | undefined>>({})

const sending = ref(false)
const response = ref<RpcResponse | null>(null)
const errorMessage = ref('')
const elapsed = ref<number | null>(null)

let timer: number | undefined

const imageSrc = computed(() => {
  if (!selected.value?.imageResult || !response.value) return null
  const result = response.value.result
  if (response.value.status === 'success' && typeof result === 'string' && result.length > 64) {
    return `data:image/png;base64,${result}`
  }
  return null
})

const resultText = computed(() => {
  if (!response.value || imageSrc.value) return ''
  const result = response.value.result
  const text = result === undefined ? '' : typeof result === 'string' ? result : JSON.stringify(result, null, 2)
  if (text.length > 100_000) {
    return text.slice(0, 100_000) + `\n\n... (共 ${text.length} 字符, 已截断, 完整内容请点「复制响应」)`
  }
  return text
})

async function loadDevices() {
  devicesLoading.value = true
  try {
    const result = await pageDevices({ page: 1, pageSize: 100 })
    const online = result.list.filter((d) => d.online)
    const previous = deviceId.value
    onlineDevices.value = online
    if (previous && !online.some((d) => d.deviceId === previous)) {
      // 当前选中设备已离线
      deviceId.value = ''
    }
    if (!deviceId.value && online.length > 0) {
      deviceId.value = online[0].deviceId
    }
  } finally {
    devicesLoading.value = false
  }
}

function onDeviceChange() {
  response.value = null
  errorMessage.value = ''
}

function selectApi(api: ApiDef) {
  selected.value = api
  response.value = null
  errorMessage.value = ''
  elapsed.value = null
  Object.keys(formValues).forEach((key) => delete formValues[key])
  for (const param of api.params) {
    formValues[param.name] = param.defaultValue ?? (param.type === 'boolean' ? false : undefined)
  }
}

async function send() {
  if (!selected.value || !deviceId.value) return
  sending.value = true
  response.value = null
  errorMessage.value = ''
  const started = performance.now()
  try {
    const params: Record<string, unknown> = {}
    for (const param of selected.value.params) {
      const value = formValues[param.name]
      if (value === undefined || value === '' || value === null) continue
      if (param.required && (value === '' || value === undefined)) {
        throw new Error(`请填写参数: ${param.label}`)
      }
      params[param.name] = param.base64 ? utf8ToBase64(String(value)) : value
    }
    const result = await callRpc(deviceId.value, selected.value.method, params)
    elapsed.value = Math.round(performance.now() - started)
    response.value = result
  } catch (e) {
    errorMessage.value = e instanceof Error ? e.message : String(e)
  } finally {
    sending.value = false
  }
}

async function copyResponse() {
  if (!response.value) return
  try {
    await navigator.clipboard.writeText(JSON.stringify(response.value.result ?? '', null, 2))
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败')
  }
}

onMounted(() => {
  loadDevices()
  timer = window.setInterval(loadDevices, 10000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.label {
  font-weight: 600;
}
.body {
  height: calc(100vh - 210px);
}
.catalog,
.detail {
  height: 100%;
  overflow: hidden;
}
.catalog :deep(.el-card__body),
.detail :deep(.el-card__body) {
  height: 100%;
  overflow: auto;
}
.api-item {
  padding: 6px 12px;
  border-radius: 4px;
  cursor: pointer;
}
.api-item:hover {
  background: #f5f7fa;
}
.api-item.active {
  background: #e6f4ff;
}
.api-method {
  font-family: monospace;
  font-size: 13px;
  color: #1677ff;
}
.api-title {
  font-size: 12px;
  color: #666;
}
.detail-header {
  display: flex;
  align-items: baseline;
  gap: 12px;
}
.detail-header .method {
  font-family: monospace;
  font-size: 18px;
  font-weight: 700;
  color: #1677ff;
}
.detail-header .title {
  font-size: 15px;
  color: #333;
}
.desc {
  margin: 8px 0 16px;
  color: #666;
  font-size: 13px;
}
.params {
  max-width: 640px;
}
.hint {
  font-size: 12px;
  color: #999;
  line-height: 1.6;
}
.no-params {
  margin-bottom: 8px;
}
.actions {
  margin-top: 16px;
  display: flex;
  align-items: center;
  gap: 12px;
}
.error {
  color: #f56c6c;
  white-space: pre-wrap;
}
.response-header {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.elapsed {
  color: #999;
  font-size: 12px;
}
.error-body {
  margin-bottom: 12px;
}
.response-json {
  background: #f5f7fa;
  border-radius: 4px;
  padding: 12px;
  font-size: 12px;
  max-height: 400px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
}
.screenshot {
  max-width: 320px;
  border: 1px solid #e8e8e8;
  border-radius: 8px;
  margin-bottom: 12px;
}
</style>
