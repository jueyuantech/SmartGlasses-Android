# Assistant Scene 模块设计说明

## 1. 文档目的

本文档用于说明当前 Assistant Scene 模块的功能设计、运行机制、状态语义、模块职责和扩展边界，便于其他开发者理解这个模块是如何工作的，以及在后续维护中应该遵守哪些分层约束。

---

## 2. 功能定位

Assistant Scene 是一套统一的语音问答能力，底层接入同一个“对话会话引擎（可替换）”，对上同时承接两种远端能力：

- 全屏 AI 问答
- 浮窗语音助手

两者共享：

- 同一个会话引擎实例（或同一个会话引擎适配器）
- 同一套本地运行时控制器
- 同一份消息历史
- 同一套会话持久化能力

两者差异主要体现在：

- 远端进入/退出协议不同
- 远端文本同步协议不同
- 本地 UI 承载形式不同

---

## 3. 两种业务形态

### 3.1 全屏 AI 问答

远端语义是设备进入 AI 页面，核心特点如下：

- 进入方式：`onViewChanged(AI)` 或 App 主动 `setView(AI)`
- 退出方式：`onViewChanged(HOME)` 或 App 主动 `setView(HOME)`
- 本地页面：`AssistantActivity`
- 远端文本更新：`updateSttInfo(AI, ...)`

当前实现中的状态名为：

- `fullScreenAiActive`

这个状态表示远端当前处于全屏 AI 页面语义中，而不是单纯表示 `AssistantActivity` 是否在前台。

### 3.2 浮窗语音助手

远端语义是设备打开 assistant 浮窗，核心特点如下：

- 打开方式：`onAssistantOpen()` 或 App 主动 `openAssistant()`
- 关闭方式：`onAssistantClose()` 或 App 主动 `closeAssistant()`
- 本地页面：`AssistantBottomDialogFragment`
- 远端文本更新：`updateAssistantSttInfo(...)`

浮窗助手主要由 `onKeywordSpotting` 触发后，由 App 根据当前状态决定是否主动调用 `openAssistant()`。

---

## 4. 触发源与路由规则

### 4.1 触发源

当前 Assistant 的主要触发源有三类：

- `AssistantActivity` 内 `pushToTalk`
- `BottomDialog` 内 `pushToTalk`
- 设备回调 `onKeywordSpotting`

### 4.2 路由优先级

全屏 AI 问答优先级高于浮窗语音助手。

#### 情况 A：`fullScreenAiActive == true`

收到 `onKeywordSpotting` 时：

- 不走浮窗链路
- 不调用 `openAssistant()`
- 直接在全屏 AI 语义下开启一轮新问答
- 远端内容同步统一走 `updateSttInfo(AI, ...)`

当前实现中，这条链路由 `AssistantController.onKeywordSpotting()` 路由到 `openInternal(resolveFullScreenAiPresentationMode(), false)`。

#### 情况 B：`fullScreenAiActive == false`

收到 `onKeywordSpotting` 时：

- 走浮窗语音助手链路
- 由 App 主动 `openAssistant()`
- 若本地位于 `HomeActivity`，则同时展示 `BottomDialog`
- 若本地不在 `HomeActivity`，则进入 Headless 运行

### 4.3 设备差异

当前实现已经按机型做了收口：

- H3：
  - 不支持 `onKeywordSpotting`
  - 不支持 `BottomDialog`
  - 仅承接全屏 AI 问答
  - 全屏 AI 通过 `VNCommon.updateSttInfo(VNConstant.View.AI, ...)` 同步
- H6：
  - 支持 `onKeywordSpotting`
  - 支持 `BottomDialog`
  - 同时支持全屏 AI 与浮窗语音助手
  - 全屏 AI 通过 `AssistantExtClient.sendUpdateSttInfo(...)` 同步
  - 浮窗助手通过 `updateAssistantSttInfo(...)` 同步

---

## 5. 本地承载模式

当前本地有三种承载模式，对应 `AssistantSceneSnapshot` 中的 `presentationMode`：

- `MODE_HEADLESS`
- `MODE_DIALOG`
- `MODE_ACTIVITY`

### 5.1 `MODE_ACTIVITY`

用于承载全屏 AI 本地页面：

- 页面类：`AssistantActivity`
- 展示完整消息历史
- 提供 `pushToTalk`
- 展示状态标签 `tv_stage`
- 展示录音波形 `waveLav`

### 5.2 `MODE_DIALOG`

用于承载 Home 页上的浮窗助手：

- 页面类：`AssistantBottomDialogFragment`
- 仅展示当前轮问题、答案、状态
- 提供 `pushToTalk`
- 交互语义与 `AssistantActivity` 对齐

### 5.3 `MODE_HEADLESS`

用于无本地界面的后台运行：

- 继续完整收音、识别、问答和远端同步
- 不展示 Activity，也不弹 Dialog
- 常见于非 Home 页收到浮窗触发，或全屏 AI 激活态下本地并不在 `AssistantActivity`

---

## 6. 核心模块职责

### 6.1 `AssistantController`

这是整个 Assistant Scene 的运行时核心控制器，主要职责包括：

- 管理会话引擎生命周期
- 管理 `fullScreenAiActive`
- 处理 `onKeywordSpotting`
- 管理 `pushToTalk` 和自动开轮
- 管理三种 presentation mode
- 管理本地 UI 状态 `UiState`
- 路由远端文本同步协议
- 处理 H3/H6 分流
- 处理指令型意图回调与设备控制动作

它相当于本场景的统一 Runtime。

### 6.2 `BailianAssistantSession`

这是“会话引擎适配器层”的一个具体实现，主要职责包括：

- 创建/销毁会话实例
- 管理音频采集（录音器）
- 支持自动开始收音或按住说话收音
- 回调识别文本 `onAsrText`
- 回调回答文本 `onAnswerText`
- 回调意图识别结果 `onIntentMatched`
- 回调会话状态变化 `onDialogStateChanged`

这一层只负责会话引擎本身，不直接承担 UI 或远端路由职责。若需要切换为任意其他大模型源，建议在保持该层对外回调语义不变的前提下替换其内部实现。

### 6.3 `AssistantSceneStore`

这是场景内的统一状态存储和订阅分发层，主要职责包括：

- 维护实时消息列表
- 维护 `fullScreenAiActive`
- 维护 `presentationMode`
- 维护 `UiState`
- 向 UI 提供快照 `AssistantSceneSnapshot`
- 通过 `AssistantSceneUpdate` 推送增量更新
- 调用 `AssistantSessionRecorder` 做持久化

### 6.4 `AssistantActivity`

这是全屏 AI 的本地页面，职责是：

- 订阅 Store 快照并渲染完整历史
- 订阅 `UiState` 并显示状态标签、波形、录音按钮
- 在进入页面时主动通知 Controller 进入全屏 AI 语义
- 在退出页面时显式调用 `setView(HOME)` 退出全屏 AI

### 6.5 `AssistantBottomDialogFragment`

这是浮窗助手在 Home 页的本地承载层，职责是：

- 订阅 `UiState`
- 展示当前轮问题、回答与状态
- 提供与 `AssistantActivity` 一致的 `pushToTalk` 交互
- 关闭时通知 Controller 结束助手

### 6.6 `AssistantSessionRecorder`

这是持久化桥接层，职责是：

- 在会话开始时创建 `SpeechSession`
- 在最终消息产生时写入 `SpeechMessage`
- 在会话结束时完成 session

当前持久化标签中：

- `funcType = "assistant"`
- `audioSource = 引擎标识（可自定义）`
- `sceneMode` 根据运行模式区分为 `full_screen_ai` 或 `floating_assistant`

---

## 7. 会话启动机制

### 7.1 两种启动模式

`AssistantController` 内部定义了两种启动模式：

- `autoTap`
- `pushToTalk`

#### `autoTap`

用于助手被打开后自动开始一轮问答：

- 会话启动后自动收音
- 依赖 VAD 自动结束说话
- 当前用于：
  - 进入全屏 AI 时自动起一轮
  - `onKeywordSpotting` 拉起问答时自动起一轮

#### `pushToTalk`

用于本地主动按住说话：

- `ACTION_DOWN` 开始一轮并启动收音
- `ACTION_UP` / `ACTION_CANCEL` 停止收音
- 不依赖自动开始

### 7.2 自动开场提示

当前实现中，自动开轮时会额外发送一条 assistant 开场提示：

- 文案：`在呢，请说`

该提示的设计目的：

- 在自动开轮场景下给本地和远端一个明确的开场反馈
- 与后续真正回答分离，不复用回答消息 ID
- 本地会记入 `AssistantSceneStore` 的 assistant 消息流
- 远端会作为一条独立消息发送

---

## 8. 消息与状态模型

### 8.1 `UiState`

`UiState` 用于描述当前轮的轻量交互状态，主要字段为：

- `stageText`
- `questionText`
- `answerText`
- `showWave`

它主要服务于按钮区与当前轮展示，不等价于完整历史。

### 8.2 `AssistantSceneMessage`

这是完整历史中的单条消息模型，包含：

- `stableId`
- `type`
- `text`
- `isFinal`
- `createdAt`

其中 `type` 当前定义为：

- `TYPE_USER`
- `TYPE_ASSISTANT`
- `TYPE_SYSTEM`
- `TYPE_HINT`

### 8.3 `AssistantSceneSnapshot`

用于对外暴露完整场景快照，包含：

- 当前 scene 是否 active
- `fullScreenAiActive`
- `presentationMode`
- `UiState`
- 完整消息列表
- 当前 sessionId

### 8.4 `AssistantSceneUpdate`

用于增量通知 UI，当前支持以下几类：

- `TYPE_INITIAL`
- `TYPE_RESET`
- `TYPE_STATE_CHANGED`
- `TYPE_MESSAGE_INSERTED`
- `TYPE_MESSAGE_UPDATED`

---

## 9. 历史记录策略

当前的历史策略是“统一消息源，按最终消息落盘”。

### 9.1 实时层

实时消息全部先进入 `AssistantSceneStore`：

- 问题文本走 `onQuestionText`
- 回答文本走 `onAnswerText`
- 系统消息走 `onSystemMessage`
- 提示消息走 `onHintMessage`

其中问答消息采用“流式更新”策略：

- 同一轮中，非 final 文本不断 update
- final 时结束该条消息并写入数据库

### 9.2 持久化层

`AssistantSessionRecorder` 只在最终文本落定后写入数据库，避免把流式中间态全部落盘。

会话粒度上：

- 开始时创建 session
- 结束时完成 session
- 中间插入 final message

---

## 10. 远端同步策略

### 10.1 统一出口

当前所有文本同步都通过 `AssistantController.sendAssistantSttInfo(...)` 出口统一分发。

输入维度包括：

- `area`
- `actionType`
- `msgType`
- `transcribe`
- `translate`
- `isFinal`
- `msgId`

### 10.2 全屏 AI 同步

当 `fullScreenAiActive == true` 时：

- 文本统一走 `updateSttInfo(AI, ...)`
- H3：直接 `VNCommon.updateSttInfo(...)`
- H6：通过 `AssistantExtClient.sendUpdateSttInfo(...)`

### 10.3 浮窗助手同步

当 `fullScreenAiActive == false` 时：

- 文本统一走 `updateAssistantSttInfo(...)`

为避免远端浮窗尚未 ready 时丢消息，当前实现增加了队列机制：

- 当 `floatingAssistantReady == false` 时先缓存到 `pendingFloatingAssistantSttInfos`
- 待浮窗打开成功后统一 flush 到远端

---

## 11. 页面交互设计

### 11.1 `AssistantActivity`

当前页面交互重点有：

- 顶部返回按钮不是简单 `finish()`，而是完整执行全屏 AI 退出流程
- 进入页面时先调用 `onFullScreenAiEntered(true)`，再请求远端 `setView(AI)`
- 页面中复用了与 BottomDialog 对齐的交互元素：
  - `tv_stage`
  - `recordContainer`
  - `ib_record`
  - `waveLav`

其中 `tv_stage` 放在按钮上方，用于展示：

- 准备中
- 正在听
- 思考中
- 回答中
- 完成，按住说话开始下一轮

### 11.2 `BottomDialog`

浮窗对话框的交互重点是：

- 仅关心当前轮状态
- 订阅 `UiState` 即可完成渲染
- 录音按钮和 `AssistantActivity` 交互一致
- 关闭时走 `onAssistantClose()`

---

## 12. 状态切换约束

### 12.1 全屏 AI 退出约束

退出 `AssistantActivity` 时必须显式：

- 调用 `onFullScreenAiExited()`
- 调用 `setView(HOME)`

这样做的原因是：

- 避免远端仍残留在 AI 视图语义
- 避免本地退出后由于状态残留导致误弹 `BottomDialog`

### 12.2 前后台与 presentation 切换

`AssistantActivity` 是否前台会影响 presentation mode，但不决定 `fullScreenAiActive` 的语义。

也就是说：

- `fullScreenAiActive` 描述远端是否处于全屏 AI 语义
- `presentationMode` 描述本地当前采用 Activity、Dialog 还是 Headless 承载

二者是相关但不同层级的概念。

---

## 13. 指令型扩展能力

当前 Assistant 不仅支持普通问答，也已具备一定的意图和指令执行能力。

在 `BailianAssistantSession.onIntentMatched(...)` 回调后，`AssistantController` 会：

- 接收意图列表
- 接收 `commandsJson`
- 对部分设备能力执行控制动作

当前代码中已经接入的方向包括：

- 查询电量
- 设置亮度
- 调整亮度
- 先回复再执行关闭等动作

因此，Assistant Scene 当前设计并不只是一个纯展示层，而是兼具：

- 问答 Runtime
- 设备指令执行编排
- 本地 UI 分发
- 远端文本同步

---

## 14. 模块总结

当前 Assistant Scene 的整体结构可以概括为：

- 一个统一的会话 Runtime（可替换任意大模型源）
- 两种远端语义：全屏 AI / 浮窗助手
- 三种本地承载：Activity / Dialog / Headless
- 一个统一 Store 承接实时状态与完整历史
- 一个 Recorder 承接会话级持久化
- 一个统一出口承接 H3/H6 和全屏/浮窗的远端同步分流

从工程职责上看，可以把当前结构理解为：

- `BailianAssistantSession`：会话引擎适配器层（可替换）
- `AssistantController`：业务运行时与路由层
- `AssistantSceneStore`：状态中心与历史桥接层
- `AssistantActivity` / `BottomDialog`：本地 UI 承载层
- `AssistantSessionRecorder`：持久化层

这份设计已经能够支撑：

- 全屏 AI 问答
- 浮窗语音助手
- 自动开轮
- 手动 push-to-talk
- 本地历史展示
- 远端实时同步
- 会话级持久化
- 一定程度的意图指令执行

后续如果继续演进，建议仍然保持这一层次划分，不要把协议细节或会话引擎/SDK 细节回流到 `Activity` 或 `Dialog` 层中。
