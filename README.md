# 灰鸟课表 · HuiniaoTimetable

灰鸟课表是一款遵循 **Miuix / HyperOS** 设计语言的现代高校 Android 课表客户端。支持教务系统网页登录导入、自动识别多家教务系统、课表本地缓存、多校区/多楼宇作息时间管理、全学期系统日历同步、以及 Android 16 胶囊锁屏上课实时更新通知（Live Updates）。

[![Platform](https://img.shields.io/badge/Platform-Android%2010%2B-brightgreen.svg)](https://developer.android.com/)
[![License](https://img.shields.io/badge/License-GPL%20v3-blue.svg)](LICENSE)
[![Design](https://img.shields.io/badge/Design-Miuix%20%2F%20HyperOS-purple.svg)](https://compose-miuix-ui.github.io/miuix/)
[![Build & Release](https://github.com/irvingwu0v0/HuiniaoTimetable/actions/workflows/release.yml/badge.svg)](https://github.com/irvingwu0v0/HuiniaoTimetable/actions/workflows/release.yml)

---

## 核心特性

### 1. Miuix 动态设计与课程配色
- **动态取色与自适应**：原生适配 Android 12+ Monet 动态色彩引擎，提供亮色与深色主题无缝切换；同时支持关闭动态色彩，采用灰鸟专属基准色盘。
- **一课一色 (Per-Course Hue)**：同一门课程在课表、桌面小组件、日程同步与通知中保持全局统一的色相；基于同一套色调板，亮色下容器色约为 Tone 90 / 文字 Tone 10，深色下为 Tone 30 / 文字 Tone 90，确保通过 WCAG AA 对比度标准。
- **中英双语**：界面、通知、桌面小组件和系统日历描述随系统语言切换；英文应用名为 **Huiniao**，并支持 Android 13+ 按应用设置语言。

### 2. 上课实时通知（Live Updates）与课前提醒
- **智能课前提醒**：开课前 15 分钟触发通知提醒，展示课程名称、授课教师、教室与上课时间。
- **上课进度常驻条**：上课期间常驻一条进度卡片，显示当前剩余时长与进度条；在支持的设备（Android 16+）接入系统 Promoted Notifications 状态栏胶囊与圆形跟踪球（Tracker Icon）。
- **权限与节假日感知**：实时通知默认关闭，开启时动态申请通知权限；法定放假停课日自动静音不提醒，调休补课日按补课计划准时推送。

### 3. 可直接编辑的课表工作区
- **周视图 / 日视图**：周视图左侧逐节显示序号和开始时间，连堂课程共用一个色块，重叠课程并排显示并以红点与红框标出冲突；日视图按时间列出当天课程，今天会标出「上课中」和「下一节」。左右滑动或 ←/→ 翻周，切周带方向过渡动画。
- **拖动调课**：长按课程浮起后拖动，落点吸附到格子；绿色可放、红色冲突或越界，松手完成。拖到可视区域边缘会自动滚动。按住 Ctrl 拖动为复制。
- **调整时长**：选中一门课后拖动底部把手增减节数，吸附到整节。
- **点空格建课**：点一次空格出现「+」，再点一次打开课程编辑器（名称、教室、教师、星期、节次、教学周、颜色、备注）。
- **作用范围**：拖动、调整时长、批量删除默认只影响「本周这一次」（记录为调课），可在外观设置里改为「每周」直接修改课程本身。
- **跨周调课 / 复制**：在课程详情里选「调到…」「复制到…」，先选目标周，再点空位放置。
- **多选与批量操作**：长按后直接松手进入多选，可批量设置颜色、本周停课或删除。
- **撤销 / 重做**：所有课表编辑都可撤销，提示条带「撤销」按钮；顶栏有撤销 / 重做按钮。
- **键盘快捷键**：Ctrl+Z / Ctrl+Shift+Z（Ctrl+Y）撤销重做，Ctrl+A 全选本周，Delete 删除选中，Esc 取消，T 回到本周，V 切换视图；选中一门课时方向键移动、Shift+↑/↓ 调整节数。

### 4. 多课表、导入核对与备份
- **多张课表**：每个学期一张，开学日期和调课记录互不串扰；可新建、复制、重命名、删除和切换，也可调整教学周数和每天节数。
- **导入可核对**：导入前列出每门课的星期、节次、周次、教室，并对比当前课表显示新增 / 移除 / 不变数量；可「更新当前课表」（保留手动课程、自定义颜色和未变化课程的调课记录）或「另存为新课表」。
- **备份与恢复**：全部课表、调课记录与外观设置可导出为 JSON 文件，恢复前完整校验并确认，越界或伪造的数据会被清洗。
- **课程页搜索**：按课程名、教师、教室或教学班即时筛选，可手动添加、编辑、删除课程。

### 5. 主题与个性化
- 浅色 / 深色 / 跟随系统；壁纸取色（Android 12+）或 8 种强调色，整套配色由 Monet 引擎从种子色生成。
- 文字大小四档、课表行高三档、课程卡片三种样式（色块 / 色条 / 描边）、24 / 12 小时制、周末显示、隐藏最后两节、卡片显示教室 / 教师、默认视图；每门课可自定义颜色（同名课程共享）。设置即时生效，可一键恢复默认。

### 6. 灵活的作息时间与多校区楼宇方案
- **标准作息内置**：默认内置高校通用标准作息（08:00 开课，两节一连堂，共 10 节课）。
- **图形化方案编辑**：支持新建、修改各校区与特定楼宇的作息方案，每节课起止时间均配备直观的时间选择器。
- **自动识别与匹配**：导入/导出 JSON 配置不再硬编码楼栋别名，系统依据课表中解析到的真实建筑名称与校区关键词动态进行最佳方案打分与匹配。
- **午休时段个性化**：主设置行直观显示「第 X 节后」，支持自动推算相邻两节课最大间隔，亦可手动指定哪节课后切入午休。

### 7. 放假安排与调休编排
- **多源节假日同步**：支持国务院公布方案，并独家支持五个少数民族自治区（新疆、西藏、宁夏、广西、内蒙古）特色放假方案。
- **源切换与网络加速**：支持快速切换放假数据源，并内置加速镜像代理选择。
- **调休补周几校准**：点击调休日期可弹窗选择所补星期、设为休息或恢复系统智能推算。

### 8. 系统日程同步与桌面小组件
- **日历一键导入与撤销**：根据全学期排课、校区作息与调休安排，全量写入系统日历（Calendar Provider），并附带课前 15 分钟系统闹钟提醒；支持在同步弹窗内「一键清除已导入日程」。
- **桌面今日课表组件**：采用系统动态取色，支持横竖自由缩放拉伸，已结课程灰色弱化、正在进行或下一节高亮强调，跨节次自动刷新。

### 9. 隐私安全与开发者调试
- **不存账号密码**：登录在 WebView 中完成，App 不保存学号与密码。网页导入后只把该教务站点的登录 Cookie 用 Android Keystore（AES-GCM）加密保存在本机，供自动同步使用；可在「设置 → 教务同步」一键退出，会话过期会自动删除。
- **网址自由配置**：支持填写所在高校的教务系统网址，无任何第三方中心服务器或隐私收集。
- **开发者调试模式**：在设置页面连续点击应用图标 10 次，解锁开发者面板，可立即触发 Live Updates 实时通知预览，便于离线测试与调试。

---

## 兼容性与运行环境

- **最低支持**：Android 10 (API 29)
- **推荐环境**：Android 12+ (支持 Monet 动态主题) / Android 16+ (完整支持 Live Updates 状态栏胶囊)
- **构建环境**：JDK 25、Android SDK 37

---

## 构建与测试

[课表设计对照与待补能力](docs/timetable-review.md)：记录了参考项目、当前差距和验证教务模板的方法。

### 导入课表

在空课表或「设置 → 导入课表」中选择来源：

- **教务网页**：输入学校 HTTPS 地址，正常完成登录，打开目标学期的课表，点「读取当前课表」。可读取页面和同源框架中的表格，不模拟学校登录协议。强智课表的「周次」若停在某一周（页面只显示那一周的课），App 会用当前登录状态自动改取「(全部)」周次的整学期课表；取不到时提示改选后再读，绝不只导入一周。
- **教务同步**：网页导入后，打开 App 时会在后台用保存的登录状态重新拉取该学期课表（可在「设置 → 教务同步」关闭或手动同步）。合并规则与「更新当前课表」相同，内容没变时不产生任何改动；会话过期、网络失败或教务返回了别的学期时本地课表保持不变，并在设置里显示原因。
- **本地文件**：选择教务系统导出的 `.xlsx` 或保存的 HTML 表格（包括实际内容为 HTML 的 `.xls`）。支持共享字符串、多行课程文本和合并单元格。多张工作表取第一张可识别的课表；文件上限 4 MiB。
- 两种方式均先预览识别结果（逐门课列出并与当前课表对比），确认后才写入。文件解析在设备上进行。

**兼容范围按结构判断，不按校名承诺。** 已用样例验证强智摘要/详情格（含同格多门课的 `-----` 分隔、`老师`/`教师` 两种标题、`[030405节]` 连写节次、单双周与不连续周次、备注行实践课、页面上的「课程属性」）、正方结构化课程块、青果风格文本格，以及星期横排/竖排的周表和明细表。明细表需有课程名称、星期、节次（或起始与结束节次），教师、地点和周次可选。纯图片、PDF、旧版二进制 XLS、没有渲染为表格的网页暂不支持；可优先尝试学校的标准 Excel 导出。

```bash
# 1. 配置 JDK 路径（示例）
export JAVA_HOME=/opt/android-studio/jbr

# 2. 运行本地测试：课表解析、编辑引擎、迁移与备份、作息匹配、节假日客户端，
#    以及 Robolectric 渲染的课表交互测试（拖动调课、点空格建课、多选、快捷键撤销）。
#    交互测试会把界面截图写到 app/build/screenshots/。
./gradlew :app:testDebugUnitTest

# 3. 编译 Debug APK
./gradlew :app:assembleDebug

# 4. 安装到连接的设备
./gradlew :app:installDebug
```

产出 APK 文件位于：`app/build/outputs/apk/debug/app-debug.apk`。

### 自动化构建发布 (GitHub Actions CI/CD)
本项目已配置 GitHub Actions 自动化流水线 (`.github/workflows/release.yml`)。每次推送（`push`）至 `main` 分支时，将自动执行编译、测试、签名打包并创建 GitHub Release 发布：
- **安装包命名规范**：`Huiniao_1.X_XXXXXX(commit号)_(时间).apk`（例如：`Huiniao_1.2_d3b81cd_20261010_165030.apk`）
- **发布页面**：前往 [Releases 页面](https://github.com/irvingwu0v0/HuiniaoTimetable/releases) 即可直接下载各版本最新签名的 APK。

---

## 架构

- **数据层（纯 Kotlin，可单元测试）**
  - `Timetable`：一张课表 = 课程（带稳定 id）+ 开学日期 + 逐次例外（`Override.Moved` / `Override.Cancelled`，以「课程 id + 原始教学周」为键）。不可变，编辑返回新对象。
  - `TimetableEdits`：移动、调整时长、复制、停课、删除、编辑、重新导入合并等全部编辑操作，统一做越界与冲突校验，返回 `EditResult.Ok` 或 `Rejected(原因)`。
  - `History`：撤销 / 重做栈，保存不可变快照。
  - `LibraryCodec` / `TimetableStore`：课表库的 JSON 编解码（也是备份格式）与原子写入；负责从旧版 SharedPreferences 迁移。
  - `UiPrefs`：个性化设置，未知值安全回退默认。
- **仓库**：`TimetableRepository` 是唯一可写入口，`state: StateFlow<AppState>` 供界面、通知、小组件和日历同步读取；编辑经 `edit()` 记录历史并在单线程上持久化。
- **界面**：Jetpack Compose + Miuix（HyperOS）组件；`ui/timetable/` 为课表工作区（网格、日视图、详情与编辑器）。

### 数据迁移

首次启动 2.0 时，旧版 `schedule_json` 与按「周#课程全部字段」保存的打包调课记录（三种历史格式）会转换为课表库 `files/timetables.json`，写入成功后才删除旧键。课程 id 由旧键稳定散列得到，因此再次导入同一份教务数据时调课记录仍能对应。课表库文件损坏时会改名保留，不会被覆盖。

## 目录结构

```
app/src/main/java/com/irvingwu/huiniaotable/
├── MainActivity.kt
├── data/
│   ├── Timetable.kt            # 课表、课次、调课例外模型与 JSON
│   ├── TimetableEdits.kt       # 纯函数编辑引擎（校验、冲突、导入合并）
│   ├── History.kt              # 撤销 / 重做
│   ├── TimetableStore.kt       # 课表库编解码、旧版迁移、原子写入
│   ├── UiPrefs.kt              # 主题与显示偏好
│   ├── TimetableRepository.kt  # AppState 与唯一写入口
│   ├── Models.kt / KbParser.kt / TimetableFile.kt / AcademicTable.kt / PeriodAxis.kt  # 课程模型与导入解析
│   ├── ClassTimes.kt / HolidayClient.kt / MakeupGuesser.kt / CalendarSyncManager.kt  # 作息、节假日、日历
│   ├── PortalSync.kt / SecureStore.kt  # 教务登录会话（加密保存）与整学期同步
│   └── Prefs.kt / HttpClient.kt / TeacherNames.kt
├── notify/                      # 课前提醒与 Live Updates
├── ui/
│   ├── AppRoot.kt               # 导航、提示条（带撤销）、备份导入导出
│   ├── timetable/               # 课表工作区：ScheduleTab、WeekGrid、DayAgenda、CourseSheets、BoardLayout
│   ├── CoursesScreen.kt         # 课程搜索与管理
│   ├── TimetablesScreen.kt      # 多课表管理
│   ├── AppearanceScreen.kt      # 外观与显示
│   ├── SettingsScreen.kt / ClassTimesScreen.kt / HolidaysScreen.kt / WebImportScreen.kt / DebugScreen.kt
│   └── theme/                   # Miuix 主题（种子色 / 壁纸取色、字号缩放）与课程调色板
└── widget/                      # 今日课表桌面小组件
```

## 开源协议

本项目基于 [GNU General Public License v3.0 (GPLv3)](LICENSE) 许可协议开源。
