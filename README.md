# AgentWork · Android 原生版（GitHub 云编译）

私有通道 Agent 执行引擎 + 极致原生 UI（零 HTML，纯 Android View 体系）。

## 兼容性

| 项目 | 值 |
|---|---|
| minSdk | 21（Android 5.0） |
| **安卓 8.1（API 27）** | **完整支持** |
| targetSdk | 28（传统存储，选图零权限） |
| 依赖 | 仅 okhttp 3.14.9（支持 Android 5.0+ 的末代稳定分支） |
| 其他 | 所有代码不使用任何 API > 21 的调用 |

## GitHub 云编译（唯一编译方式）

1. 把整个 `agentwork-android` 目录推到 GitHub 仓库（根目录 = 本目录，即 `settings.gradle` 在仓库根部）
2. 仓库 → Actions → 自动触发 `Build APK`（或手动 workflow_dispatch）
3. 完成后在 Actions 运行详情页下载 artifact **AgentWork-APK**（`app-debug.apk`）
4. 传到手机安装

工作流：JDK 17 + Gradle 8.7 + AGP 8.1.4，全部自动配置，无需任何密钥。

## 功能总览

### 核心
- **Token 自挖取**（Root 读取官方 App 凭据）+ 请求签名（时间戳变形 + MD5）
- **会话续接**：`conversation_id` 复用 + 增量消息发送
- **40012 风控降级**：历史截断 → 仅本轮，两级自动回落
- **流式打字机**：SSE 逐段回调，AI 回复实时逐字上屏
- **多步闭环 20 步**：命令执行 → 结果回灌 → 自检 → 继续/终止
- **死循环拦截**：同一命令连续出现即终止
- **安全闸门**：全盘删除/格式化/写块设备类**硬拦截**；reboot/卸载/rm -rf 类**弹窗人工确认**

### 痛点根治：会话持久化 + 多会话管理
- 每个会话独立落盘 `files/sessions/{id}.json`（UI 消息 + 引擎上下文 + conversation_id）
- **退出应用 / 清理后台 / 杀进程**后重新进入：当前会话原样恢复，上下文续接，直接继续对话
- **会话管理页**（标题栏「会话」）：列表按更新时间倒序，显示标题/时间/条数；点击切换（上下文自动跟随）、长按重命名/删除
- 会话标题自动取首条任务消息前 16 字；旧版单会话文件自动迁移
- 「新会话」创建并切换，旧会话保留随时切回

### 背景系统（背景分离）
- 三种模式：**纯色**（8 色板）/ **静态图片**（相册选取，content:// 直读零权限）/ **动态渐变**（暗夜极光 / 深海蓝调 / 熔岩砖红，14 秒流光循环）
- **背景分离开关**：聊天区可独立透出全局背景；关闭则恢复纯色底省电清晰
- 三级透明度独立可调：全局背景浓度 / 聊天遮罩浓度 / 气泡不透明度
- 竖屏 / 横屏双布局自动切换（横屏宽幅排版）

### DSH 插件与项目市场（Agent 化）
自定义插件格式 `.dsh`（JSON 清单），插件可改：主题强调色、气泡双色、全局背景（色/图/动态）、**系统提示词附加段**、**快捷指令**（注入聊天页快捷条）。

**市场工作流（全 AI 参与，带工作流日志）：**
1. 用自然语言描述想找什么（如「找赛博朋克风格的聊天主题」「帮我找能部署博客的项目」）
2. Agent 日志区实时展示全过程：`▸ 思考中解析意图 → ⚙ 调用 github_search → ✓ 获取 15 条 → ✓ AI 点评完成`
3. AI 自动拆英文关键词 → GitHub 检索 → AI 逐条生成中文点评（特点一句话）+ 星标收藏热度
4. 结果列表行尾带动作按钮：
   - **主题插件模式**：「下载」→ 自动选文件 → `.attheme` 解析 → **完全复刻**为 DSH（气泡双色 + 全局底色 + 内嵌壁纸图还原 + 强调色自动取色）→ 安装
   - **开源项目模式**：「部署」→ 自动生成部署任务 → 回聊天页由 Agent 全自动执行：克隆（--depth=1 省流量）→ 读 README 与构建脚本 → 前置检查 → 缺依赖自动装（国内镜像加速）→ 构建部署 → 报告启动方式
5. 本地导入 `.dsh` / `.attheme`；已装插件点击激活/停用、长按删除

### 执行引擎增强
- **前置检查**：每轮任务开始前真实探测工具链（git/python/pip/gcc/clang/node/npm/java/curl…）与剩余存储，结果注入上下文——AI 从第一步就知道缺什么
- **语言全覆盖**：Python / C / C++（clang）/ Node / Java（openjdk-17）/ Go，缺什么装什么，编译报错自己读自己修
- **依赖与速度**：pip 国内镜像（清华源）、git 大仓库 `--depth=1`、大文件 `curl -L -o`、已有依赖绝不重复装
- **步数随意调**：设置页 3-50 步自由设定（默认 20），复杂部署任务调大即可

### 其他
- 代码块深色卡片渲染 + `**加粗**` 染色（MarkdownLite，零库）
- 工具执行卡片：状态点（执行中/成功/失败）+ 结果展开收起
- 快捷指令条（内置 3 条 + 插件注入）
- 长按消息：复制 / 删除
- 发送按钮运行中变「停止」，随时中断 Agent
- 流式打字机 90ms 节流合并刷新，长文本不卡列表

## DSH 插件格式规范

```json
{
  "format": "dsh",
  "name": "暗夜砖红",
  "author": "who",
  "version": 1,
  "colors": {
    "accent": "#C0392B",
    "bubbleUser": "#8C2F24",
    "bubbleAI": "#232A33",
    "bgColor": "#0E1116"
  },
  "background": { "type": "dynamic", "scheme": 0 },
  "promptAppend": "追加到系统提示词的段落（可选）",
  "quickCommands": [
    { "label": "磁盘体检", "text": "帮我做一次磁盘占用体检" }
  ]
}
```

`background.type` = `color` / `image`（需先有壁纸文件）/ `dynamic`（scheme: 0 极光 / 1 深海 / 2 熔岩）。

## 项目结构

```
agentwork-android/
├── .github/workflows/android.yml     # 云编译工作流
├── settings.gradle / build.gradle / gradle.properties
└── app/
    ├── build.gradle                  # minSdk 21 / targetSdk 28 / okhttp
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/agentwork/app/
        │   ├── AgentEngine.java      # 核心引擎（签名/续接/降级/流式/安全闸门）
        │   ├── ChatStore.java        # 会话持久化（痛点根治）
        │   ├── Prefs.java            # 设置存储（含插件覆盖键）
        │   ├── Msg.java              # 消息模型
        │   ├── ChatAdapter.java      # 聊天列表适配器
        │   ├── MarkdownLite.java     # 轻量渲染
        │   ├── BgView.java           # 背景系统（色/图/动态流光）
        │   ├── DshPlugin.java        # DSH 插件模型
        │   ├── ThemeConverter.java   # Telegram 主题 → DSH 转换器
        │   ├── PluginManager.java    # 插件安装/激活/下载
        │   ├── MainActivity.java     # 聊天主界面
        │   ├── SettingsActivity.java # 外观设置
        │   └── PluginMarketActivity.java # 插件市场
        └── res/ (layout 竖横双套 / values / drawable)
```

## 首次启动

1. 安装 APK → 打开，授予 Root 授权（su）
2. 标题栏显示「私有通道 · 已连接」即 Token 就绪
3. 直接下发任务；体验背景系统去「设置」；换主题去「插件市场」
