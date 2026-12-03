/** 远程操作接口目录, 元数据整理自 app-paw docs/local-api.md */

export type ParamType = 'number' | 'string' | 'boolean'

export interface ParamDef {
  name: string
  label: string
  type: ParamType
  required?: boolean
  placeholder?: string
  defaultValue?: string | number | boolean
  hint?: string
  /** 用户输入明文, 发送前转为 base64 填入该字段 */
  base64?: boolean
}

export interface ApiDef {
  method: string
  title: string
  description: string
  params: ParamDef[]
  /** 响应 result 为 base64 PNG, 页面转为图片预览 */
  imageResult?: boolean
}

export interface ApiGroup {
  name: string
  apis: ApiDef[]
}

export const API_GROUPS: ApiGroup[] = [
  {
    name: '基础',
    apis: [
      { method: 'ping', title: '连通测试', description: '测试设备连通性，应答 pong', params: [] },
      { method: 'version', title: 'App 版本', description: '获取设备端 App 版本号', params: [] },
      { method: 'time', title: '设备时间', description: '设备当前时间（Unix 毫秒时间戳）', params: [] },
      { method: 'timezone/get', title: '时区', description: '设备时区（IANA 标识，如 Asia/Shanghai）', params: [] },
    ],
  },
  {
    name: '读取',
    apis: [
      {
        method: 'state',
        title: '完整状态',
        description: '界面元素树 + 手机状态（当前应用/焦点/键盘可见性）',
        params: [
          { name: 'filter', label: '过滤小元素', type: 'boolean', defaultValue: true, hint: 'false 保留 <1% 可见性的小元素' },
        ],
      },
      {
        method: 'a11y_tree',
        title: '界面元素树',
        description: '可见元素树（带 overlay 索引），用于定位可点击元素坐标',
        params: [],
      },
      { method: 'phone_state', title: '手机状态', description: '当前应用、焦点元素、键盘可见性', params: [] },
      { method: 'packages', title: '应用列表', description: '所有可启动的应用包名', params: [] },
      {
        method: 'screenshot',
        title: '截屏',
        description: '截取当前屏幕，返回 base64 PNG（页面自动转为图片预览）',
        params: [{ name: 'hideOverlay', label: '隐藏悬浮层', type: 'boolean', defaultValue: true }],
        imageResult: true,
      },
    ],
  },
  {
    name: '操作',
    apis: [
      {
        method: 'tap',
        title: '点击',
        description: '点击屏幕坐标（可先用「界面元素树/截屏」定位坐标）',
        params: [
          { name: 'x', label: 'X 坐标', type: 'number', required: true, placeholder: '如 540' },
          { name: 'y', label: 'Y 坐标', type: 'number', required: true, placeholder: '如 1200' },
        ],
      },
      {
        method: 'swipe',
        title: '滑动',
        description: '从起点滑动到终点',
        params: [
          { name: 'startX', label: '起点 X', type: 'number', required: true },
          { name: 'startY', label: '起点 Y', type: 'number', required: true },
          { name: 'endX', label: '终点 X', type: 'number', required: true },
          { name: 'endY', label: '终点 Y', type: 'number', required: true },
          { name: 'duration', label: '时长(ms)', type: 'number', hint: '可选，默认系统值' },
        ],
      },
      {
        method: 'global',
        title: '全局动作',
        description: '执行全局动作（1 返回 / 2 主页 / 3 最近任务 / 6 锁屏 / 8 截屏 / 9 通知栏）',
        params: [
          { name: 'action', label: '动作 ID', type: 'string', required: true, placeholder: '如 1' },
        ],
      },
    ],
  },
  {
    name: '应用',
    apis: [
      {
        method: 'app',
        title: '启动应用',
        description: '按包名启动应用',
        params: [
          { name: 'package', label: '包名', type: 'string', required: true, placeholder: '如 com.eglepaw.app' },
          { name: 'activity', label: 'Activity', type: 'string', hint: '可选，默认启动入口' },
          { name: 'stopBeforeLaunch', label: '先停止再启动', type: 'boolean', defaultValue: false },
        ],
      },
      {
        method: 'app/stop',
        title: '停止应用',
        description: '尽力停止应用（非特权方式）',
        params: [{ name: 'package', label: '包名', type: 'string', required: true }],
      },
      {
        method: 'app/deep-link',
        title: '打开深链',
        description: '通过 URI 隐式 Intent 打开（任意自定义 scheme 交给系统解析）',
        params: [
          { name: 'deepLink', label: 'URI', type: 'string', required: true, placeholder: '如 myapp://path' },
          { name: 'package', label: '限定包名', type: 'string', hint: '可选，留空交给系统解析' },
          { name: 'action', label: 'Action', type: 'string', hint: '可选，默认 android.intent.action.VIEW' },
        ],
      },
      {
        method: 'app/deep-links',
        title: '查询深链声明',
        description: '读取应用 Manifest 中声明的深链（不启动应用）',
        params: [{ name: 'package', label: '包名', type: 'string', required: true }],
      },
      {
        method: 'app/deep-link/resolve',
        title: '解析深链',
        description: '检查 Android 解析器是否匹配该深链（不启动应用）',
        params: [
          { name: 'package', label: '包名', type: 'string', required: true },
          { name: 'deepLink', label: 'URI', type: 'string', required: true },
          { name: 'action', label: 'Action', type: 'string', hint: '可选' },
        ],
      },
    ],
  },
  {
    name: '键盘 / 剪贴板',
    apis: [
      {
        method: 'keyboard/input',
        title: '输入文本',
        description: '在当前焦点输入框输入文本（需设备端选择鹰爪键盘；输入内容自动转 base64）',
        params: [
          { name: 'base64_text', label: '文本内容', type: 'string', required: true, base64: true },
          { name: 'clear', label: '先清空输入框', type: 'boolean', defaultValue: true },
        ],
      },
      { method: 'keyboard/clear', title: '清空输入框', description: '清空当前焦点输入框内容', params: [] },
      {
        method: 'keyboard/key',
        title: '按键',
        description: '发送按键（Android 键码：66 回车 / 67 退格 / 61 Tab / 111 Esc / 3 Home / 4 返回）',
        params: [{ name: 'key_code', label: '键码', type: 'number', required: true, placeholder: '如 66' }],
      },
      { method: 'clipboard/get', title: '读剪贴板', description: '读取剪贴板文本（需鹰爪键盘）', params: [] },
      {
        method: 'clipboard/set',
        title: '写剪贴板',
        description: '设置剪贴板文本',
        params: [{ name: 'text', label: '文本内容', type: 'string', required: true }],
      },
    ],
  },
  {
    name: '配置',
    apis: [
      {
        method: 'overlay_offset',
        title: '悬浮层偏移',
        description: '设置悬浮高亮层的垂直像素偏移',
        params: [{ name: 'offset', label: '偏移(px)', type: 'number', required: true, placeholder: '如 100' }],
      },
      {
        method: 'socket_port',
        title: '本机 HTTP 端口',
        description: '修改设备端本地 HTTP 服务端口（默认 8080）',
        params: [{ name: 'port', label: '端口', type: 'number', required: true, placeholder: '如 8080' }],
      },
      {
        method: 'screen/keepAwake/set',
        title: '设置屏幕常亮',
        description: '开启/关闭屏幕常亮看门狗',
        params: [{ name: 'enabled', label: '开启', type: 'boolean', required: true, defaultValue: true }],
      },
      { method: 'screen/keepAwake/status', title: '屏幕常亮状态', description: '查询常亮看门狗状态', params: [] },
    ],
  },
  {
    name: '短信',
    apis: [
      {
        method: 'sms/capabilities',
        title: '短信能力',
        description: '网关开关、权限、短信可用性、订阅卡信息',
        params: [],
      },
      {
        method: 'sms/send',
        title: '发送短信',
        description: '发送一条短信（需设备端开启短信网关并授予 SEND_SMS）',
        params: [
          { name: 'phone_number', label: '手机号', type: 'string', required: true, placeholder: '如 +8613800138000' },
          { name: 'message', label: '内容', type: 'string', required: true },
          { name: 'message_id', label: '消息ID', type: 'string', hint: '可选，用于后续查状态' },
          { name: 'delivery_report', label: '送达报告', type: 'boolean' },
        ],
      },
      {
        method: 'sms/status',
        title: '发送状态',
        description: '查询最近发送的短信状态',
        params: [{ name: 'message_id', label: '消息ID', type: 'string', required: true }],
      },
      {
        method: 'sms/messages/list',
        title: '短信列表',
        description: '读取设备短信（需 READ_SMS）',
        params: [
          { name: 'box', label: '信箱', type: 'string', hint: '可选，如 inbox/sent' },
          { name: 'limit', label: '条数', type: 'number' },
          { name: 'phone_number', label: '号码过滤', type: 'string' },
        ],
      },
      {
        method: 'sms/messages/get',
        title: '短信详情',
        description: '读取一条短信（需 READ_SMS）',
        params: [{ name: 'sms_id', label: '短信ID', type: 'string', required: true }],
      },
    ],
  },
  {
    name: '文件',
    apis: [
      { method: 'files/list', title: '列目录', description: '列出目录内容（Android 11+）', params: [{ name: 'path', label: '路径', type: 'string', required: true, placeholder: '如 /sdcard/DCIM' }] },
      { method: 'files/download', title: '读文件', description: '读取文件内容（Android 11+）', params: [{ name: 'path', label: '路径', type: 'string', required: true }] },
      { method: 'files/upload', title: '写文件', description: '写入文件内容（Android 11+）', params: [{ name: 'path', label: '路径', type: 'string', required: true }, { name: 'data', label: '内容(base64)', type: 'string', required: true, base64: true }] },
      { method: 'files/delete', title: '删除文件', description: '删除文件或目录（Android 11+）', params: [{ name: 'path', label: '路径', type: 'string', required: true }] },
      { method: 'files/fetch', title: '下载到设备', description: '从 URL 下载文件到设备路径（Android 11+）', params: [{ name: 'url', label: 'URL', type: 'string', required: true }, { name: 'path', label: '保存路径', type: 'string', required: true }] },
      { method: 'files/push', title: '推送文本', description: '推送文本内容到设备文件（Android 11+）', params: [{ name: 'url', label: 'URL', type: 'string', required: true }, { name: 'path', label: '保存路径', type: 'string', required: true }] },
    ],
  },
  {
    name: '其他',
    apis: [
      {
        method: 'install',
        title: '安装 APK',
        description: '从 URL 安装 APK（支持 split；需设备端允许未知来源安装）',
        params: [
          { name: 'urls', label: 'APK 地址', type: 'string', required: true, placeholder: '多个用逗号分隔', hint: '多个地址用英文逗号分隔' },
          { name: 'hideOverlay', label: '隐藏悬浮层', type: 'boolean', defaultValue: true },
        ],
      },
      {
        method: 'location/get',
        title: '设备位置',
        description: '获取设备经纬度（需设备端开启位置共享且定位权限为始终允许）',
        params: [],
      },
    ],
  },
]

export function utf8ToBase64(text: string): string {
  const bytes = new TextEncoder().encode(text)
  let binary = ''
  bytes.forEach((b) => (binary += String.fromCharCode(b)))
  return btoa(binary)
}
