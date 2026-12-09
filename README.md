# 万能转发器（ZhuoYue UrlFeeder）

> **前置引导**：如需初始化受管设备，请先进入恢复模式将设备恢复至出厂模式，通过飞行模式漏洞进入原生设置，开启开发者模式与 ADB 后，使用 `adb install` 安装本应用即可正常使用。

面向 **Lenovo TB337FC 学习平板（ZUI 16 / Android 13）** 及 Android 7.0–14 设备的本地连接与设备工作台。  
包名 `com.helper.urlfeeder`，**纯 Android Framework View（无 XML 布局、无 AndroidX/Gradle 依赖）**，命令行工具链直接构建。

---

## v8.00 · Apple HIG & Liquid Glass 视觉与交互重构

- **自适应 Liquid Glass 光学材质**：支持 **自动（跟随系统 / 壁纸亮度自检适配）/ 浅色 / 深色** 外观模式，提供 **标准磨砂 / 极透清澈** 两种玻璃质感与 5 档浓度调节；悬浮控件具备降采样背景折射、斜向高光倒角描边（Specular Rim）与手指追踪焦散光晕。
- **响应式浮岛导航（iOS / iPadOS 26 风格）**：
  - **宽屏平板横屏（`>= 840dp`）**：左侧可折叠悬浮液态玻璃 Sidebar + 右侧多列工作台 / 多列应用网格。
  - **窄屏 / 平板竖屏（`< 840dp`）**：底部悬浮液态玻璃胶囊 TabBar（支持水平拖拽扫选、下滑微缩、上滑回弹）+ 顶部随滚动折叠的大标题胶囊 + Scroll Edge 渐隐过渡。
- **控件与衬底分离**：仅悬浮导航、搜索胶囊、操作栏、Sheet/Alert 与悬浮球采用液态玻璃；内容列表采用洁净的 Inset Grouped 分组卡片、弹簧开关（`LiquidSwitch`）与滑动分段胶囊（`LiquidSegmentedControl`）。
- **统一 Sheet 与胶囊弹窗**：关于、设备自检、应用详情、应用选择器、备份恢复及所有确认对话框均重构为支持下拉手势关闭与背景景深缩放的 `LiquidSheet` / `LiquidAlert`。
- **SF Symbols 矢量图标与分级排版**：全套自绘圆角矢量路径图标；UI 正文使用思源黑体（Source Han Sans CN），网址、包名、IP 规则、ADB 命令与日志保留 `Fira Code` 等宽字体。

---

## 核心功能一览

- **总览**：网址输入 / 粘贴 → 智能轮换浏览器打开；一键开网（清除管控防火墙规则）；外网连通检测（bilibili / bing / qq / 163）；清理后台；ADB 调试入口；核心状态速览与最近活动日志。
- **应用**：悬浮液态玻璃搜索胶囊 + 阻尼弹簧下拉刷新 + 宽屏多列网格 / 窄屏分组列表 + 长按弹出应用详情 Sheet（启动 / 卸载）。
- **设备**：Shizuku 授权与命令指引、无障碍静默截图辅助、Lawnchair / 卓越桌面切换、网络守护（常驻自动开网）、上报域名 VPN 拦截、FlClash 覆写脚本导出、防火墙 IP 拦截与规则管理。
- **控制**：液态玻璃悬浮球（贴边弹簧吸附、闲置自动半隐、单击极坐标双层轮盘、双击截图、长按清理后台）、尺寸分段调节、快捷动作与自定义应用排序。
- **系统**：状态总览与隐私安全诊断报告、设备自检、完整操作日志（`AuditLog`）、默认浏览器与默认应用关联、外观/玻璃/壁纸预设、设置备份与恢复、GitHub 同签名自更新。

详细操作说明见 [万能转发器使用说明.md](./万能转发器使用说明.md)。

---

## 目录结构

```text
├── app/
│   ├── AndroidManifest.xml
│   ├── assets/fonts/                 # FiraCodeNerdFontMono & SourceHanSansCN
│   ├── res/                          # 自适应图标与 Edge-to-Edge 主题配置
│   └── src/com/helper/urlfeeder/
│       ├── MainActivity.java         # 主工作台（5 板块响应式导航 + Sheet 管理）
│       ├── LiquidGlass.java          # 阻尼弹簧引擎、光学玻璃采样与 ScrollEdge
│       ├── HgComponents.java         # HIG 组件库（TabBar/Sidebar/Switch/Sheet/Alert）
│       ├── UiStyle.java              # 自适应浅/深/通透色板与触感系统
│       ├── SfIcons.java              # SF Symbols 风格 Canvas 矢量图标工厂
│       ├── Fonts.java                # 分级字体管理（UI 无衬线 / 技术等宽）
│       ├── FloatBallService.java     # 液态玻璃悬浮球与两级极坐标轮盘服务
│       ├── StatusActivity.java       # 状态总览与诊断报告导出
│       ├── RulesActivity.java        # 系统防火墙黑白名单与快照管理
│       ├── AuditActivity.java        # 完整操作审计日志查看与导出
│       └── ...                       # GuardService, BlockVpnService, ShizukuUtil 等
├── .github/workflows/build-apk.yml   # GitHub Actions 自动编译与 Release 发布
├── build.sh                          # 本地 / CI 通用命令行构建脚本
├── dist/urlfeeder-latest.apk         # 预编译签名安装包（供应用内自更新下载）
└── 万能转发器使用说明.md
```

---

## 依赖与构建

### 运行时依赖

Shizuku API 在构建时自动从 Maven Central 下载（无需提交 jar 到仓库）：  
`dev.rikka.shizuku:{api,aidl,provider}:13.1.5`

### 本地构建

需要 JDK 17（或 JDK 8+）+ Android SDK（`platforms;android-34` + `build-tools;34.0.0`）：

```bash
./build.sh dist/urlfeeder-latest.apk
```

### GitHub Actions 自动编译

`push` / `PR` / 手动 `workflow_dispatch` / 发布 `Release` 时自动执行构建：
- 产物作为 **artifact** 上传；
- 推送主分支或手动触发时自动更新 `latest` Release 中的 `urlfeeder-latest.apk`（使用仓库内固定密钥 `keystore/urlfeeder.jks` 签名，支持保留设置覆盖升级）。

---

## 合规说明

本工具部分能力用于规避组织白名单管控（网络/桌面），仅限本人设备技术研究与合法使用。
