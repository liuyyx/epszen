# Epsilon → OpenZen 移植规则（所有移植 worker 必读）

源：C:/Users/liuyyx/Desktop/01-我的世界/eps-plus/Epsilon eps plus/Epsilon/common/src/main/java/com/github/epsilon
目标工程：C:/Users/liuyyx/Desktop/epszen（MC 1.20.1 / Forge 47 / Java 17）

## 硬约束
1. 这是跨版本重写，不是复制。禁止把 Epsilon 的 26.2 API 代码原样搬过来。
2. 禁止 stub、TODO、空方法、假实现、静默吞异常。无法在 1.20.1 表达的功能：不写假代码，在报告里列出并在本文件末尾"未移植项"记录原因。
3. 只写 src/main/java/shit/zen/epsilon/ 下的新文件；不要修改 OpenZen 原有 62 个模块和任何核心类。注册由集成 worker 统一做。
4. Java 17 语法；不得用 switch 模式匹配、虚拟线程等 21+ 特性。records 可用。
5. 每个移植模块一个文件，类名 Epsilon<原名>，例如 EpsilonFlight；包为 shit.zen.epsilon.modules.impl.<combat|player|movement|render>。

## API 映射
- com.github.epsilon.modules.Module → shit.zen.modules.Module（abstract，构造 super("显示名", Category.X)，public 构造，public static INSTANCE 在构造中赋值）
- @EventHandler + EventBus → @EventTarget（shit.zen.event.EventTarget）+ OpenZen 事件类 shit.zen.event.impl.*
- Cancellable.cancel() → event.setCancelled(true)，并自行检查 isCancelled()
- boolSetting/intSetting/doubleSetting/enumSetting → shit.zen.settings.impl.BooleanSetting / NumberSetting / ModeSetting；NumberSetting 构造 (name, default, min, max, step)；ModeSetting 用 withDefault(...) 与 is(...)
- mc → 继承的 static Minecraft mc（shit.zen.ClientBase）
- nullCheck() → 自己判断 mc.player == null || mc.level == null
- onEnable/onDisable → @Override public void onEnable()/onDisable()，调用 super
- SendPositionEvent → shit.zen.event.impl.MotionEvent（先读该事件类确认可写字段）
- PacketEvent.Send/Receive → shit.zen.event.impl.PacketEvent / PacketSendEvent / ReceivePacketEvent（先读源码确认语义）
- PlayerTickEvent.Pre / ClientTickEvent → TickEvent / PreTickEvent / GameTickEvent
- Render3DEvent → RenderEvent；Render2DEvent.HUD → GlRenderEvent / Render2DEvent
- KeyPressEvent → KeyEvent
- RotationUtils/Rot2f/RaycastUtility/BlockUtils/InvUtils → 优先用 shit.zen.utils.game.RotationUtil / RayTraceUtil / BlockUtil / PlayerUtil / ItemUtil 与 shit.zen.utils.rotation.Rotation；缺失能力在 shit.zen.epsilon.util 下新建小型适配类，基于 OpenZen 已有 API 实现，不得引用 26.2 类。
- 渲染：Epsilon 的 Lumin/Render2DScheduler/Render3DScheduler/UiScene 在 1.20.1 不存在；改用 shit.zen.render.DrawContext（经 GlRenderEvent）与 shit.zen.utils.render.RenderUtil（经 RenderEvent/Render2DEvent）+ Fonts/FontStore。
- 模块间引用：Epsilon 的 Xxx.INSTANCE 改为对应 OpenZen 模块单例（若存在）或 shit.zen.epsilon.modules.impl.* 的移植单例。

## 作业流程
1. 读源模块全文与其直接依赖的关键类（只读取需要的）。
2. 读 1-2 个 OpenZen 同类模块/事件/工具类确认真实 API。
3. 写目标文件，保持源模块的设置项名称、默认值、核心算法与行为分支。
4. 自检：所有 import 都能在目标工程解析；无 26.2 专有类；无 Java 21+ 语法。
5. 报告：新增文件列表、依赖的尚未存在的适配类列表、未移植项及原因。

## 验收
目标工程 ./gradlew.bat compileJava 零错误。集成 worker 负责把所有新模块加入 shit.zen.manager.ModuleManager.initModules()。

## 未移植项
（暂无；如发现无法在 1.20.1 表达的功能，在此记录原因。）
