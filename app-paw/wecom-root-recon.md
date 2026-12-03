# WeCom Root Recon — 通讯录/消息数据面勘探（P0）

> 内部调研笔记，不是协议契约（契约在 `docs/wecom.md`）。
> 勘探对象：真机 `cueasg495lusvwwo`，企微 `com.tencent.wework` **5.0.8**（versionCode 70675），
> root = Magisk（`su` → uid=0, context `u:r:magisk:s0`），SELinux Enforcing。
> 勘探日期：2026-11-15。

## 1. 存储布局（关键结论）

企微 5.x 的**账号主数据不在 `databases/`**，而在 per-account profile 目录：

```
/data/data/com.tencent.wework/
├── databases/                      # 只有外围小库（config/mail/webview 等）
│   └── 1688856815828423.db         # 24KB, 明文 SQLite, 无联系人/消息（名字唬人）
├── app_data/
│   ├── local_storage_index.db      # 明文, 仅 FileTracking/MD5Record 文件指纹, 无用
│   └── Profiles/
│       ├── <md5-like hash>/        # = 一个已登录账号（hash→uin 映射待解析,
│       │   ├── Contact/            #   参考 corp_data.json / t_data / shared_prefs）
│       │   │   ├── Contact.db      # ★通讯录主库, 【加密 WCDB】
│       │   │   ├── Contact.db-shm/-wal
│       │   │   └── extraUserInfo_kv_storage_.json   # ★明文 KV, 按需缓存
│       │   ├── Messages1/
│       │   │   ├── Info.db         # ★消息主库, 【加密 WCDB】(278KB + 15MB WAL)
│       │   │   ├── InfoCFTS.db     # 全文索引(FTS), 同加密
│       │   │   └── Session.db      # 会话列表, 同加密
│       │   └── Config/ Customer/ ...（63~66 个业务子目录）
│       └── ...
└── files/imagecache/imagemsg2/     # 图片消息缓存（外部存储 Android/data/...）
    files/filecache/<uin>/          # 文件消息下载缓存（同上）
```

## 2. 加密现状（决策核心）

- **Contact.db / Info.db / Session.db 全部加密**：文件头非 `SQLite format 3`（随机字节）。
- 加密实现：`lib/arm64/libwcdb.so`（WCDB = 微信系 sqlcipher 封装）。
- 密钥不在任何明文配置里可寻（shared_prefs 部分目录 root 直读受限）。
- **按需缓存实锤**：`extraUserInfo_kv_storage_.json` 明文 KV，
  `ExtraUserInfoKey_2_<userid>` = userid→别名映射（46 条，远小于企业全量），
  `ExtraUserInfoKey_3_<userid>` = protobuf，解码可见 **姓名+手机号**，但只有看过详情页的用户才有 →
  **DB 纯直读拿不到全量电话/邮箱，此假设成立**。

## 3. 闸门测试结果

| 闸门 | 结果 |
|---|---|
| `su -c` 提权 | ✅ uid=0, magisk 上下文, 自动授权 |
| 读企微私有目录 | ✅（databases/app_data/Profiles 均可; shared_prefs 部分受限） |
| 读 `/proc/<pid>/maps` | ✅ 可读 |
| 读 `/proc/<pid>/mem`（映射偏移） | ✅ 可读（偏移 0 会 I/O error，属正常） |
| 企微运行时拉起 | ✅ `am start -n com.tencent.wework/.launch.LaunchSplashActivity` |

→ **内存提取 sqlcipher 密钥路线在本设备可行**（WCDB 密钥 32B，运行期驻留内存；
自校验法：候选密钥逐一解 page1 比对 `SQLite format 3` 头，不依赖硬编码偏移）。

## 4. 待解参数（解密 spike 的工作清单）

- [ ] WCDB cipher 参数（page_size / kdf_iter / HMAC on-off）——sqlcipher 默认与 WCDB 默认不同，需对 Contact.db 实测
- [ ] 密钥提取的内存扫描窗口（heap anon 区间过滤，减小扫描量）
- [ ] Profiles hash ↔ uin 映射（多账号定位各自 profile）
- [ ] 密钥生命周期（重登/改密是否轮换——影响是否需要每次同步时重新提取）

## 5. 解密 Spike 结论（2026-11-15 实测）

**密钥提取路线：不可行（time-box 内）**
- 内存转储：native anon ~400MB + dalvik ~1.7GB，多轮滑动窗口自校验扫描
- 覆盖变体：raw 32B/16B、hex 串、CBC（ct@0/8/16 × IV 全窗口）、CTR/GCM（nonce 从 header 构造）
- 全部 NO KEY → WeCom（turing 风控栈）对 sqlcipher 密钥做了内存混淆（分割/异或/白盒）
- 另证：page1 [0:8] 固定 + [8:16] 随写变化 → 非标准 sqlcipher 盐布局，Tencent fork 有定制

**页缓存收割路线：可行，已打通数据验证** ✅
- 前提：联系人页必须被 UI 加载过（启动页空转时缓存里没有数据）
- 实操：`am start` → `input tap` 进通讯录 tab → 内存转储（native ~420MB, dd 分块 90s）→ 解析
- 实测收获（native_dump2.bin）：
  - 45 个明文 SQLite 页头（WCDB 解密页缓存），Contact.db(160页) page1×2 处
  - schema 叶子页可直接解析：StaffNode_0（组织树）、FTS5_HOT_USER2/COLD_USER2（14 列用户搜索索引）、
    ExtraContactInfo（remarks/user_info blob/corp_name）、PHONEITEM2、WXITEM1、CONVERSATION/MESSAGE
  - 花名册叶子页（0x13c2c408）完整解密记录：姓名、手机号、邮箱/别名、英文名、unionid、头像 URL、
    86 国码、protobuf user_info blob（含部门等扩展信息）
- 生产化要点：
  1. 页归属按"记录形状签名"匹配（列数+字段模式+头像 URL 特征），schema 漂移要告警
  2. 完整性闸门：收割条数 vs UI 可见条数（如「共 N 人」），不足则 RPA 滚动/搜索补加载
  3. 多账号按 rowid（=uid/uin 域）区分归属
  4. 转储体积 ~420MB：设备端 dd ~90s + adb pull ~10s，日级可接受
- 后续可选：frida hook WCDB sqlite3_key 直接拿明文密钥 → 整库离线解密（需额外基础设施，未验证）

## 6. 决策记录（更新）

- 通讯录路线用户已定向「DB 定期拉取全量字段」；因加密墙，密钥解密 spike 未通过（见 §5）。
  **最终路线：RPA 触发加载 + root 内存页缓存收割**（拿全字段：姓名/手机/邮箱/部门/头像），
  RPA 列表扫描降级为兜底与完整性校验源（「共 N 人」比对）。
- 消息库同样加密 → 历史近 50 条维持 RPA 翻页解析路线（本就如此设计，不受影响）；
  Info.db 解密页缓存同样存在，未来如需"免 UI 读历史"可复用本收割方案。
- 收发媒体不受影响（走 imagecache/filecache 外部存储 + RPA 触发下载）。
- 本地样本文件（含解密联系人数据，敏感）在 wecom-recon 临时目录：Contact.db 样本、
  keyhunt.c、两份 dump（共 ~2.6GB）——归档或删除由使用者决定。
