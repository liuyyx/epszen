package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import shit.zen.ClientBase;
import shit.zen.epsilon.ysm.RawYsmModel;
import shit.zen.epsilon.ysm.YsmAnimationPlayer;
import shit.zen.epsilon.ysm.YsmModelData;
import shit.zen.epsilon.ysm.YsmModelParser;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.settings.impl.StringSetting;

/**
 * <p>数据链与源一致：模型目录 / .ysm → {@link YsmModelParser} → {@link RawYsmModel}
 * → {@link YsmModelData}（骨骼 + 四边形，顶点已换算为方块单位）→ 逐骨骼矩阵 →
 * {@link VertexConsumer}。</p>
 *
 * <p>26.2 的 {@code SubmitNodeCollector} / {@code AvatarRenderState} / WebGPU 管线没有
 * 1.20.1 对应物。本移植改用 patch 在 {@code LivingEntityRenderer.render} 的
 * {@code EntityModel.renderToBuffer} 调用点替换身体几何，并在
 * {@code ItemInHandRenderer.renderPlayerArm} 替换第一人称手臂；两者都使用当前
 * {@link PoseStack} 与 {@link MultiBufferSource}，因此原版的实体变换链（身体朝向、
 * 呼吸、游泳、睡觉等）无需复刻。源在提交点通过“HEAD 矩阵逆变换”换成自己复制的
 * 变换链，这里直接沿用已存在的 1.20.1 变换链，几何位置等价且不会污染 GL 状态。</p>
 *
 * <p>源第一人称手臂位于 {@code AvatarRenderer} 的屏幕空间；1.20.1 手臂位于
 * {@code ItemInHandRenderer} 的手持空间，故这里复刻 1.20.1 原生手臂的
 * 平移/旋转链，再施加 YSM 的镜像，而不是逐字复制 26.2 的坐标。</p>
 */
public class EpsilonYsmModel extends Module {

    public static EpsilonYsmModel INSTANCE;

    public enum AnimationMode {
        Vanilla, OpenYsm
    }

    /** head, body, leftArm, rightArm, leftLeg, rightLeg × (xRot, yRot, zRot)。 */
    private static final float[] VANILLA_BONE_ROTATIONS = new float[18];

    private static final String[] CHARACTER_ONLY_AUXILIARY_TOKENS = {
            "background", "sign", "ground", "flower", "bed", "ghost", "cat",
            "particle", "effect", "beam", "trail", "arrow", "projectile",
            "pole", "rail", "board", "vehicle", "car", "wheel", "tyre", "door",
            "computer", "monitor", "suitcase", "lamp", "broom", "gui"
    };

    // ===== 11 个设置：名称、默认值、范围与源模块一致 =====
    public final ModeSetting modelPreset = new ModeSetting(
            "Model", "Auto", "Alice", "Boqijiang", "ToyotaAe86", "Yatuoya", "Custom"
    ).withDefault("Auto");
    public final StringSetting customPath = new StringSetting(
            "Custom Path", "", () -> this.modelPreset.is("Custom"));
    public final NumberSetting scale = new NumberSetting("Scale", 1.0, 0.1, 5.0, 0.05);
    public final ModeSetting animation = new ModeSetting(
            "Animation", "Vanilla", "OpenYsm").withDefault("Vanilla");
    /** 空 = 全部；"关键词" = 只渲染包含关键词；"!关键词" = 排除。 */
    public final StringSetting boneFilter = new StringSetting("Bone Filter", "");
    public final BooleanSetting characterOnly = new BooleanSetting("Character Only", true);
    public final BooleanSetting showItem = new BooleanSetting("Show Item", true);
    public final NumberSetting itemScale = new NumberSetting("Item Scale", 1.0, 0.1, 5.0, 0.05);
    public final BooleanSetting flipLeftWalk = new BooleanSetting(
            "Flip Left Walk", false, () -> this.animation.is("Vanilla"));
    public final BooleanSetting flipRightWalk = new BooleanSetting(
            "Flip Right Walk", false, () -> this.animation.is("Vanilla"));
    public final BooleanSetting flipOther = new BooleanSetting(
            "Flip Other Anim", false, () -> this.animation.is("Vanilla"));

    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "epsilon-ysm-loader");
        thread.setDaemon(true);
        return thread;
    });

    private YsmModelData model;
    private YsmModelData armModel;
    private YsmAnimationPlayer animationPlayer;
    private YsmAnimationPlayer armAnimationPlayer;
    private final IdentityHashMap<YsmModelData, boolean[]> characterFilterCache = new IdentityHashMap<>();
    private ResourceLocation textureLocation;
    private float modelHorizontalScale = 1.0f;
    private float modelVerticalScale = 1.0f;
    private String loadedKey = "";
    private boolean loadingModel;
    private int loadGeneration;
    private int textureCounter;
    private int failCount;
    private boolean failedLogged;

    private float[] poseRotationX = new float[0];
    private float[] poseRotationY = new float[0];
    private float[] poseRotationZ = new float[0];
    private float[] posePositionX = new float[0];
    private float[] posePositionY = new float[0];
    private float[] posePositionZ = new float[0];
    private float[] poseScaleX = new float[0];
    private float[] poseScaleY = new float[0];
    private float[] poseScaleZ = new float[0];
    private float[] armPoseRotationX = new float[0];
    private float[] armPoseRotationY = new float[0];
    private float[] armPoseRotationZ = new float[0];
    private float[] armPosePositionX = new float[0];
    private float[] armPosePositionY = new float[0];
    private float[] armPosePositionZ = new float[0];
    private float[] armPoseScaleX = new float[0];
    private float[] armPoseScaleY = new float[0];
    private float[] armPoseScaleZ = new float[0];

    private Matrix4f[] poseLocal = new Matrix4f[0];
    private Matrix4f[] poseGlobal = new Matrix4f[0];
    private boolean[] poseComputed = new boolean[0];
    private Matrix4f[] armLocal = new Matrix4f[0];
    private Matrix4f[] armGlobal = new Matrix4f[0];
    private boolean[] armComputed = new boolean[0];

    /** 只在一次 render 调用期间为真，供 patch 跳过原版盔甲/渲染层。 */
    private boolean handling;

    private record LoadedModel(YsmModelData model, YsmModelData armModel,
                               YsmAnimationPlayer animationPlayer, YsmAnimationPlayer armAnimationPlayer,
                               float horizontalScale, float verticalScale, String defaultTexture) {
    }

    public EpsilonYsmModel() {
        super("Ysm Model", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() {
        this.loadModel();
    }

    @Override
    protected void onDisable() {
        this.loadGeneration++;
        this.loadingModel = false;
        this.model = null;
        this.armModel = null;
        this.animationPlayer = null;
        this.armAnimationPlayer = null;
        this.characterFilterCache.clear();
        this.modelHorizontalScale = 1.0f;
        this.modelVerticalScale = 1.0f;
        this.loadedKey = "";
        this.handling = false;
        this.releaseTexture();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (!this.isEnabled() || this.loadingModel || mc == null || mc.level == null) {
            return;
        }
        if (!this.selectionKey().equals(this.loadedKey)) {
            this.loadModel();
        }
    }

    // ===== 模型加载 =====

    private String selectionKey() {
        String path = this.modelPreset.is("Custom") ? this.customPath.getValue() : "";
        return this.modelPreset.getValue() + "|" + (path == null ? "" : path);
    }

    private static Path root() {
        Path local = Paths.get(mc.gameDirectory.getAbsolutePath(), "config", "epsilon", "ysm");
        if (Files.isDirectory(local)) {
            return local;
        }
        return Paths.get(System.getProperty("user.home"), ".epsilon", "ysm");
    }

    private Path resolveModelPath() {
        if (this.modelPreset.is("Custom")) {
            return this.resolveCustom(this.customPath.getValue());
        }
        String name = this.modelPreset.getValue();
        if (!"Auto".equals(name)) {
            Path directory = root().resolve(presetDirectory(name));
            if (Files.exists(directory)) {
                return directory;
            }
            return this.resourceDirectory(presetDirectory(name));
        }
        return this.resolveAuto();
    }

    private static String presetDirectory(String preset) {
        return switch (preset) {
            case "Alice" -> "Alice";
            case "Boqijiang" -> "boqijiang";
            case "ToyotaAe86" -> "toyota_ae86";
            case "Yatuoya" -> "yatuoya";
            default -> "";
        };
    }

    private Path resolveCustom(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            Path direct = Paths.get(raw);
            if (Files.exists(direct)) {
                return direct;
            }
        } catch (Exception ignored) {
            // 非法路径交给下面的相对路径与资源定位处理。
        }
        try {
            Path relative = root().resolve(raw);
            if (Files.exists(relative)) {
                return relative;
            }
        } catch (Exception ignored) {
            // 同上。
        }
        return null;
    }

    private Path resolveAuto() {
        Path root = root();
        if (Files.isDirectory(root)) {
            try (Stream<Path> dirs = Files.list(root)) {
                List<Path> candidates = dirs
                        .filter(Files::isDirectory)
                        .filter(d -> Files.exists(d.resolve("ysm.json"))
                                || Files.exists(d.resolve("models").resolve("main.json")))
                        .sorted()
                        .toList();
                if (!candidates.isEmpty()) {
                    return candidates.get(0);
                }
            } catch (Exception ignored) {
                // 目录不可读时继续找文件与内置资源。
            }
            try (Stream<Path> files = Files.list(root)) {
                List<Path> candidates = files
                        .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ysm"))
                        .sorted()
                        .toList();
                if (!candidates.isEmpty()) {
                    return candidates.get(0);
                }
            } catch (Exception ignored) {
                // 同上。
            }
        }
        return this.resourceDirectory("Alice");
    }

    /** 内置模型目录：源包资源在开发环境中是目录，打包后不可转为 Path，此时返回 null。 */
    private Path resourceDirectory(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        try {
            var url = getClass().getResource("/assets/epsilon/ysm/builtin/" + name + "/ysm.json");
            if (url == null) {
                return null;
            }
            if ("file".equalsIgnoreCase(url.getProtocol())) {
                return Paths.get(url.toURI()).getParent();
            }
        } catch (Exception ignored) {
            // jar 内的模型需要用 zipfs 解包；目标工程当前没有内置模型资源。
        }
        return null;
    }

    private void loadModel() {
        if (this.loadingModel) {
            return;
        }
        this.loadingModel = true;
        final int generation = ++this.loadGeneration;
        final String requestedKey = this.selectionKey();
        this.model = null;
        this.armModel = null;
        this.characterFilterCache.clear();
        this.releaseTexture();

        Path file = this.resolveModelPath();
        if (file == null) {
            this.loadingModel = false;
            ClientBase.logger.info("[Ysm Model] model not found: {}", requestedKey);
            this.toggle();
            return;
        }

        LOADER.submit(() -> {
            LoadedModel result = null;
            Throwable failure = null;
            try {
                RawYsmModel raw = YsmModelParser.parse(file);
                if (raw == null || raw.mainEntity == null || raw.mainEntity.mainModel == null) {
                    throw new IllegalStateException("no main model in " + file);
                }
                stripNonCharacterGeometry(raw, this.modelPreset.getValue());
                YsmModelData mainModel = YsmModelParser.buildModel(raw);
                RawYsmModel.RawGeometry rawArm = raw.mainEntity.armModel;
                if (rawArm == null || rawArm.bones.isEmpty()) {
                    rawArm = raw.mainEntity.mainModel;
                }
                YsmModelData armGeometry = rawArm == null ? null : YsmModelParser.buildArmModel(rawArm);
                float width = raw.properties == null ? 1.0f : raw.properties.widthScale;
                float height = raw.properties == null ? 1.0f : raw.properties.heightScale;
                if (!Float.isFinite(width) || width <= 0.0f) width = 1.0f;
                if (!Float.isFinite(height) || height <= 0.0f) height = 1.0f;
                result = new LoadedModel(mainModel, armGeometry,
                        new YsmAnimationPlayer(raw, mainModel.boneIndex, false),
                        armGeometry == null ? null : new YsmAnimationPlayer(raw, armGeometry.boneIndex, true),
                        width, height,
                        raw.properties == null ? null : raw.properties.defaultTexture);
            } catch (Throwable t) {
                failure = t;
            }
            final LoadedModel loaded = result;
            final Throwable error = failure;
            mc.execute(() -> {
                if (generation != this.loadGeneration || !this.isEnabled()) {
                    return;
                }
                this.applyLoadResult(requestedKey, loaded, error, file);
            });
        });
    }

    private void applyLoadResult(String requestedKey, LoadedModel loaded, Throwable failure, Path file) {
        this.loadingModel = false;
        if (failure != null || loaded == null) {
            ClientBase.logger.warn("[Ysm Model] load failed: {}", file, failure);
            this.toggle();
            return;
        }
        this.model = loaded.model();
        this.armModel = loaded.armModel();
        this.animationPlayer = loaded.animationPlayer();
        this.armAnimationPlayer = loaded.armAnimationPlayer();
        this.modelHorizontalScale = loaded.horizontalScale();
        this.modelVerticalScale = loaded.verticalScale();
        this.textureLocation = this.registerTexture(loaded.defaultTexture());
        this.loadedKey = requestedKey;
        this.failCount = 0;
        this.failedLogged = false;
        ClientBase.logger.info("[Ysm Model] loaded {} bones, {} textures{}",
                this.model.bones.size(), this.model.textures.size(),
                this.armModel == null ? "" : ", " + this.armModel.bones.size() + " arm bones");
    }

    private ResourceLocation registerTexture(String defaultTexture) {
        if (this.model == null || this.model.textures.isEmpty()) {
            return null;
        }
        try {
            byte[] png = defaultTexture == null ? null : this.model.textures.get(defaultTexture);
            if (png == null) {
                png = this.model.textures.values().iterator().next();
            }
            if (png == null || png.length == 0) {
                return null;
            }
            NativeImage image = NativeImage.read(new ByteArrayInputStream(png));
            DynamicTexture texture = new DynamicTexture(image);
            ResourceLocation location = new ResourceLocation("epsilon", "ysm_model_" + this.textureCounter++);
            mc.getTextureManager().register(location, texture);
            return location;
        } catch (IOException | RuntimeException e) {
            ClientBase.logger.warn("[Ysm Model] texture registration failed", e);
            return null;
        }
    }

    private void releaseTexture() {
        if (this.textureLocation != null && mc != null && mc.getTextureManager() != null) {
            mc.getTextureManager().release(this.textureLocation);
            this.textureLocation = null;
        }
    }

    /**
     * 展示几何裁剪：导出常把场景/告示牌/粒子挂在 Root 下。保留无 Root 的载具类模型，
     * 以及波奇酱/丰田 AE86 这类整包本身就是角色的模型。
     */
    private static void stripNonCharacterGeometry(RawYsmModel raw, String preset) {
        if (raw == null || raw.mainEntity == null || isPreservedModel(raw, preset)) {
            return;
        }
        stripBranches(raw.mainEntity.mainModel);
        stripBranches(raw.mainEntity.armModel);
    }

    private static boolean isPreservedModel(RawYsmModel raw, String preset) {
        String mode = preset.toLowerCase(Locale.ROOT);
        String metadata = raw.metadata == null || raw.metadata.name == null
                ? "" : raw.metadata.name.toLowerCase(Locale.ROOT);
        return mode.contains("boqijiang") || mode.contains("toyota") || mode.contains("ae86")
                || metadata.contains("boqijiang") || metadata.contains("波奇")
                || metadata.contains("toyota") || metadata.contains("ae86");
    }

    private static void stripBranches(RawYsmModel.RawGeometry geometry) {
        if (geometry == null || geometry.bones == null || geometry.bones.isEmpty()) {
            return;
        }
        Map<String, RawYsmModel.RawBone> byName = new HashMap<>();
        boolean hasRoot = false;
        for (RawYsmModel.RawBone bone : geometry.bones) {
            if (bone == null || bone.name == null) {
                continue;
            }
            byName.putIfAbsent(bone.name, bone);
            if ("root".equals(normalizeBoneName(bone.name))) {
                hasRoot = true;
            }
        }
        if (!hasRoot) {
            return;
        }
        Map<String, String> branchByBone = new HashMap<>();
        Set<String> characterBranches = new LinkedHashSet<>();
        boolean foundAnchor = false;
        for (RawYsmModel.RawBone bone : geometry.bones) {
            if (bone == null || bone.name == null) {
                continue;
            }
            String branch = findRootBranch(bone, byName);
            branchByBone.put(bone.name, branch);
            if (isCharacterAnchor(bone.name)) {
                foundAnchor = true;
                if (branch != null) {
                    characterBranches.add(branch);
                }
            }
        }
        if (!foundAnchor || characterBranches.isEmpty()) {
            return;
        }
        Set<String> removed = new LinkedHashSet<>();
        geometry.bones.removeIf(bone -> {
            if (bone == null || bone.name == null) {
                return true;
            }
            if ("root".equals(normalizeBoneName(bone.name))) {
                return false;
            }
            String branch = branchByBone.get(bone.name);
            boolean remove = branch == null || !characterBranches.contains(branch);
            if (remove) {
                removed.add(bone.name);
            }
            return remove;
        });
        for (RawYsmModel.RawBone bone : geometry.bones) {
            if (bone.parentName != null && removed.contains(bone.parentName)) {
                bone.parentName = "";
            }
        }
    }

    private static String findRootBranch(RawYsmModel.RawBone bone,
                                         Map<String, RawYsmModel.RawBone> byName) {
        RawYsmModel.RawBone current = bone;
        Set<String> visited = new LinkedHashSet<>();
        while (current != null && current.name != null && visited.add(current.name)) {
            String parentName = current.parentName;
            if (parentName == null || parentName.isEmpty()) {
                return current.name;
            }
            RawYsmModel.RawBone parent = byName.get(parentName);
            if (parent == null || "root".equals(normalizeBoneName(parent.name))) {
                return current.name;
            }
            current = parent;
        }
        return bone.name;
    }

    private static boolean isCharacterAnchor(String name) {
        String n = normalizeBoneName(name);
        return n.equals("mallbody") || n.equals("allbody") || n.equals("upbody")
                || n.equals("mupbody") || n.equals("mupperbody") || n.equals("upperbody")
                || n.equals("allhead") || n.equals("head") || n.equals("arm")
                || n.equals("leftarm") || n.equals("rightarm") || n.equals("downbody")
                || n.equals("leg") || n.equals("leftleg") || n.equals("rightleg");
    }

    private static String normalizeBoneName(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT)
                .replace("_", "").replace("-", "").replace(" ", "");
    }

    // ===== 第三人称接管 =====

    public boolean isHandling() {
        return this.handling;
    }

    public void endThirdPerson() {
        this.handling = false;
    }

    public boolean replaceBody(LivingEntityRenderer<?, ?> renderer, LivingEntity entity,
                               PoseStack poseStack, MultiBufferSource buffers,
                               int packedLight, float partialTick) {
        if (!this.isActive() || entity != mc.player || entity.isInvisible()) {
            return false;
        }
        this.handling = true;
        try {
            if (renderer.getModel() instanceof HumanoidModel<?> humanoid) {
                sampleVanillaBoneRotations(humanoid);
            }
            int boneCount = this.model.bones.size();
            this.ensurePoseCapacity(boneCount);
            prepareBindPose(this.model, this.poseRotationX, this.poseRotationY, this.poseRotationZ,
                    this.posePositionX, this.posePositionY, this.posePositionZ,
                    this.poseScaleX, this.poseScaleY, this.poseScaleZ);

            boolean openYsm = this.animation.is("OpenYsm")
                    && this.animationPlayer != null
                    && this.animationPlayer.hasAnimations()
                    && this.animationPlayer.apply((LocalPlayer) entity, partialTick,
                    this.poseRotationX, this.poseRotationY, this.poseRotationZ,
                    this.posePositionX, this.posePositionY, this.posePositionZ,
                    this.poseScaleX, this.poseScaleY, this.poseScaleZ);
            if (openYsm) {
                this.applyHeadTracking();
                this.applyVanillaSwing((LocalPlayer) entity, partialTick);
            } else {
                this.applyVanillaAnimation((LocalPlayer) entity);
            }

            double s = this.scale.getValue().doubleValue();
            if (!Double.isFinite(s) || s <= 0.0) {
                this.handling = false;
                return false;
            }
            poseStack.pushPose();
            try {
                poseStack.scale((float) (s * this.modelHorizontalScale),
                        (float) (s * this.modelVerticalScale),
                        (float) (s * this.modelHorizontalScale));
                this.ensureMatrixCapacity(boneCount);
                buildLocalMatrices(this.model, this.poseLocal,
                        this.poseRotationX, this.poseRotationY, this.poseRotationZ,
                        this.posePositionX, this.posePositionY, this.posePositionZ,
                        this.poseScaleX, this.poseScaleY, this.poseScaleZ);
                computeGlobals(this.model, this.poseLocal, this.poseGlobal, this.poseComputed);
                boolean[] draw = this.drawMask(this.model);
                emitGeometry(this.model, this.poseGlobal, draw, poseStack, buffers, packedLight);
                this.renderHeldItems((LocalPlayer) entity, poseStack, buffers, packedLight);
            } finally {
                poseStack.popPose();
            }
            return true;
        } catch (Throwable t) {
            this.handling = false;
            if (++this.failCount > 20) {
                ClientBase.logger.error("[Ysm Model] repeated render failures, disabling", t);
                this.toggle();
            } else if (!this.failedLogged) {
                this.failedLogged = true;
                ClientBase.logger.error("[Ysm Model] render failed", t);
            }
            return false;
        }
    }

    // ===== 第一人称手臂接管 =====

    /**
     * patch 在 {@code ItemInHandRenderer.renderPlayerArm} HEAD 调用；返回 true 表示
     * 已用 YSM 手臂几何替换原版手部，调用方取消原方法。
     */
    public boolean replaceArm(AbstractClientPlayer player, HumanoidArm arm,
                              PoseStack poseStack, MultiBufferSource buffers,
                              int packedLight, float partialTick) {
        YsmModelData data = this.armModel;
        if (!this.isEnabled() || data == null || data.bones.isEmpty()
                || this.textureLocation == null || player != mc.player) {
            return false;
        }
        try {
            int boneCount = data.bones.size();
            this.ensureArmPoseCapacity(boneCount);
            prepareBindPose(data, this.armPoseRotationX, this.armPoseRotationY, this.armPoseRotationZ,
                    this.armPosePositionX, this.armPosePositionY, this.armPosePositionZ,
                    this.armPoseScaleX, this.armPoseScaleY, this.armPoseScaleZ);
            if (this.armAnimationPlayer != null && this.armAnimationPlayer.hasAnimations()) {
                this.armAnimationPlayer.apply((LocalPlayer) player, partialTick,
                        this.armPoseRotationX, this.armPoseRotationY, this.armPoseRotationZ,
                        this.armPosePositionX, this.armPosePositionY, this.armPosePositionZ,
                        this.armPoseScaleX, this.armPoseScaleY, this.armPoseScaleZ);
            }
            this.ensureArmMatrixCapacity(boneCount);
            buildLocalMatrices(data, this.armLocal,
                    this.armPoseRotationX, this.armPoseRotationY, this.armPoseRotationZ,
                    this.armPosePositionX, this.armPosePositionY, this.armPosePositionZ,
                    this.armPoseScaleX, this.armPoseScaleY, this.armPoseScaleZ);
            computeGlobals(data, this.armLocal, this.armGlobal, this.armComputed);

            boolean[] draw = new boolean[boneCount];
            for (int i = 0; i < boneCount; i++) {
                draw[i] = this.shouldRenderBone(data, i)
                        && this.isHandBone(data, i, arm)
                        && this.matchesFilter(data.bones.get(i));
            }

            poseStack.pushPose();
            try {
                // 1.20.1 原版手臂空间的手持变换链（ItemInHandRenderer.renderPlayerArm）。
                // 26.2 的 AvatarRenderer 屏幕空间 ±0.25/1.8 在这里没有对应物。
                float side = arm == HumanoidArm.LEFT ? 1.0f : -1.0f;
                float swing = player.getAttackAnim(partialTick);
                float sqrt = Mth.sqrt(swing);
                float y = -0.3f * sqrt * Mth.PI;
                float x = 0.4f * sqrt * Mth.TWO_PI;
                float z = -0.4f * swing * Mth.PI;
                poseStack.translate(side * (y + 0.64f), x - 0.6f, z - 0.72f);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * 45.0f));
                float attack = Mth.sin(swing * swing * Mth.PI);
                float bob = Mth.sin(sqrt * Mth.PI);
                poseStack.mulPose(Axis.YP.rotationDegrees(side * bob * 70.0f));
                poseStack.mulPose(Axis.ZP.rotationDegrees(side * attack * -20.0f));
                poseStack.mulPose(Axis.ZP.rotationDegrees(side * 120.0f));
                poseStack.mulPose(Axis.XP.rotationDegrees(200.0f));
                poseStack.mulPose(Axis.YP.rotationDegrees(side * -135.0f));
                poseStack.translate(side * 5.6f, 0.0f, 0.0f);
                // YSM/OpenYSM 第一人称手臂的镜像约定（源在屏幕空间做同样的两次取反）。
                poseStack.scale(-1.0f, -1.0f, 1.0f);
                emitGeometry(data, this.armGlobal, draw, poseStack, buffers, packedLight);
            } finally {
                poseStack.popPose();
            }
            return true;
        } catch (Throwable t) {
            if (!this.failedLogged) {
                this.failedLogged = true;
                ClientBase.logger.error("[Ysm Model] first-person arm render failed", t);
            }
            return false;
        }
    }

    // ===== 几何提交 =====

    private void emitGeometry(YsmModelData data, Matrix4f[] globals, boolean[] draw,
                              PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        ResourceLocation texture = this.textureLocation != null
                ? this.textureLocation : DefaultPlayerSkin.getDefaultSkin();
        VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutout(texture));
        Matrix3f normalMatrix = new Matrix3f();
        Vector3f transformedPosition = new Vector3f();
        Vector3f transformedNormal = new Vector3f();
        for (int i = 0; i < data.bones.size(); i++) {
            if (i >= draw.length || !draw[i] || i >= globals.length) {
                continue;
            }
            Matrix4f global = globals[i];
            if (global == null || !isFinite(global)) {
                continue;
            }
            normalMatrix.set(global).invert().transpose();
            if (!isFinite(normalMatrix)) {
                continue;
            }
            for (YsmModelData.Cube cube : data.bones.get(i).cubes) {
                for (YsmModelData.Quad quad : cube.quads) {
                    if (!isFinite(quad.normal) || !isFinite(quad.positions) || !isFinite(quad.uvs)) {
                        continue;
                    }
                    normalMatrix.transform(quad.normal, transformedNormal);
                    if (transformedNormal.lengthSquared() < 1.0e-12f) {
                        continue;
                    }
                    transformedNormal.normalize();
                    for (int v = 0; v < 4; v++) {
                        global.transformPosition(quad.positions[v], transformedPosition);
                        consumer.vertex(poseStack.last().pose(),
                                        transformedPosition.x, transformedPosition.y, transformedPosition.z)
                                .color(255, 255, 255, 255)
                                .uv(quad.uvs[v].x, quad.uvs[v].y)
                                .overlayCoords(OverlayTexture.NO_OVERLAY)
                                .uv2(packedLight)
                                .normal(poseStack.last().normal(),
                                        transformedNormal.x, transformedNormal.y, transformedNormal.z)
                                .endVertex();
                    }
                }
            }
        }
    }

    private static boolean isFinite(Matrix4f matrix) {
        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 4; column++) {
                if (!Float.isFinite(matrix.get(row, column))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isFinite(Matrix3f matrix) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                if (!Float.isFinite(matrix.get(row, column))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isFinite(Vector3f vector) {
        return vector != null && Float.isFinite(vector.x)
                && Float.isFinite(vector.y) && Float.isFinite(vector.z);
    }

    private static boolean isFinite(Vector3f[] vectors) {
        if (vectors == null) {
            return false;
        }
        for (Vector3f vector : vectors) {
            if (!isFinite(vector)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isFinite(Vector2f[] uvs) {
        if (uvs == null) {
            return false;
        }
        for (org.joml.Vector2f uv : uvs) {
            if (uv == null || !Float.isFinite(uv.x) || !Float.isFinite(uv.y)) {
                return false;
            }
        }
        return true;
    }

    // ===== 骨骼矩阵 =====

    private static void prepareBindPose(YsmModelData data, float[] rx, float[] ry, float[] rz,
                                        float[] px, float[] py, float[] pz,
                                        float[] sx, float[] sy, float[] sz) {
        for (int i = 0; i < data.bones.size(); i++) {
            YsmModelData.Bone bone = data.bones.get(i);
            rx[i] = finite(bone.rotX);
            ry[i] = finite(bone.rotY);
            rz[i] = finite(bone.rotZ);
            px[i] = py[i] = pz[i] = 0.0f;
            sx[i] = sy[i] = sz[i] = 1.0f;
        }
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0.0f;
    }

    private static float finiteScale(float value) {
        return Float.isFinite(value) && Math.abs(value) > 1.0e-5f ? value : 1.0f;
    }

    private static void buildLocalMatrices(YsmModelData data, Matrix4f[] local,
                                           float[] rx, float[] ry, float[] rz,
                                           float[] px, float[] py, float[] pz,
                                           float[] sx, float[] sy, float[] sz) {
        for (int i = 0; i < data.bones.size() && i < local.length; i++) {
            YsmModelData.Bone bone = data.bones.get(i);
            float pivotX = finite(bone.pivotX) / 16.0f;
            float pivotY = finite(bone.pivotY) / 16.0f;
            float pivotZ = finite(bone.pivotZ) / 16.0f;
            local[i].identity()
                    .translate(-finite(px[i]) / 16.0f, finite(py[i]) / 16.0f, finite(pz[i]) / 16.0f)
                    .translate(pivotX, pivotY, pivotZ)
                    .rotateZ(finite(rz[i]))
                    .rotateY(finite(ry[i]))
                    .rotateX(finite(rx[i]))
                    .scale(finiteScale(sx[i]), finiteScale(sy[i]), finiteScale(sz[i]))
                    .translate(-pivotX, -pivotY, -pivotZ);
            if (!isFinite(local[i])) {
                local[i].identity();
            }
        }
    }

    private static void computeGlobals(YsmModelData data, Matrix4f[] local,
                                       Matrix4f[] global, boolean[] computed) {
        Arrays.fill(computed, false);
        for (int i = 0; i < data.bones.size(); i++) {
            computeGlobal(data, i, local, global, computed);
        }
    }

    private static void computeGlobal(YsmModelData data, int index, Matrix4f[] local,
                                      Matrix4f[] global, boolean[] computed) {
        if (index < 0 || index >= data.bones.size() || index >= local.length
                || index >= global.length || computed[index]) {
            return;
        }
        computed[index] = true; // 同时作为环检测的哨兵：畸形父链不会递归爆栈。
        global[index].set(local[index]);
        int parent = data.bones.get(index).parentIndex;
        if (parent >= 0 && parent < data.bones.size() && parent < local.length && parent != index) {
            computeGlobal(data, parent, local, global, computed);
            if (isFinite(global[parent])) {
                global[parent].mul(local[index], global[index]);
            }
        }
        if (!isFinite(global[index])) {
            global[index].identity();
        }
    }

    private void ensurePoseCapacity(int boneCount) {
        if (this.poseRotationX.length >= boneCount) {
            return;
        }
        this.poseRotationX = new float[boneCount];
        this.poseRotationY = new float[boneCount];
        this.poseRotationZ = new float[boneCount];
        this.posePositionX = new float[boneCount];
        this.posePositionY = new float[boneCount];
        this.posePositionZ = new float[boneCount];
        this.poseScaleX = new float[boneCount];
        this.poseScaleY = new float[boneCount];
        this.poseScaleZ = new float[boneCount];
    }

    private void ensureArmPoseCapacity(int boneCount) {
        if (this.armPoseRotationX.length >= boneCount) {
            return;
        }
        this.armPoseRotationX = new float[boneCount];
        this.armPoseRotationY = new float[boneCount];
        this.armPoseRotationZ = new float[boneCount];
        this.armPosePositionX = new float[boneCount];
        this.armPosePositionY = new float[boneCount];
        this.armPosePositionZ = new float[boneCount];
        this.armPoseScaleX = new float[boneCount];
        this.armPoseScaleY = new float[boneCount];
        this.armPoseScaleZ = new float[boneCount];
    }

    private void ensureMatrixCapacity(int boneCount) {
        if (this.poseLocal.length >= boneCount) {
            return;
        }
        this.poseLocal = fillMatrices(boneCount);
        this.poseGlobal = fillMatrices(boneCount);
        this.poseComputed = new boolean[boneCount];
    }

    private void ensureArmMatrixCapacity(int boneCount) {
        if (this.armLocal.length >= boneCount) {
            return;
        }
        this.armLocal = fillMatrices(boneCount);
        this.armGlobal = fillMatrices(boneCount);
        this.armComputed = new boolean[boneCount];
    }

    private static Matrix4f[] fillMatrices(int count) {
        Matrix4f[] matrices = new Matrix4f[count];
        for (int i = 0; i < count; i++) {
            matrices[i] = new Matrix4f();
        }
        return matrices;
    }

    // ===== 动画：原版骨骼绑定与翻转 =====

    private static void sampleVanillaBoneRotations(HumanoidModel<?> model) {
        float[] out = VANILLA_BONE_ROTATIONS;
        out[0] = model.head.xRot;
        out[1] = model.head.yRot;
        out[2] = model.head.zRot;
        out[3] = model.body.xRot;
        out[4] = model.body.yRot;
        out[5] = model.body.zRot;
        out[6] = model.leftArm.xRot;
        out[7] = model.leftArm.yRot;
        out[8] = model.leftArm.zRot;
        out[9] = model.rightArm.xRot;
        out[10] = model.rightArm.yRot;
        out[11] = model.rightArm.zRot;
        out[12] = model.leftLeg.xRot;
        out[13] = model.leftLeg.yRot;
        out[14] = model.leftLeg.zRot;
        out[15] = model.rightLeg.xRot;
        out[16] = model.rightLeg.yRot;
        out[17] = model.rightLeg.zRot;
        for (int i = 0; i < out.length; i++) {
            out[i] = finite(out[i]);
        }
    }

    private int findVanillaTorsoBone() {
        String[] names = {"UpperBody", "Body", "UpBody", "MUpperBody", "MUpBody"};
        for (String wanted : names) {
            for (int i = 0; i < this.model.bones.size(); i++) {
                String actual = this.model.bones.get(i).name;
                if (actual != null && actual.equalsIgnoreCase(wanted)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private boolean isDescendantOf(int index, int ancestor) {
        int current = index;
        Set<Integer> visited = new LinkedHashSet<>();
        while (current >= 0 && current < this.model.bones.size() && visited.add(current)) {
            current = this.model.bones.get(current).parentIndex;
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }

    private void applyVanillaAnimation(LocalPlayer player) {
        float[] rotation = VANILLA_BONE_ROTATIONS;
        // YSM 与原版 X/Y 取反、Z 保持。
        float headX = -rotation[0];
        float headY = -rotation[1];
        float headZ = rotation[2];
        float bodyX = -rotation[3];
        float bodyY = -rotation[4];
        float bodyZ = rotation[5];
        float leftArmX = -rotation[6];
        float leftArmY = -rotation[7];
        float leftArmZ = rotation[8];
        float rightArmX = -rotation[9];
        float rightArmY = -rotation[10];
        float rightArmZ = rotation[11];
        float leftLegX = -rotation[12];
        float leftLegY = -rotation[13];
        float leftLegZ = rotation[14];
        float rightLegX = -rotation[15];
        float rightLegY = -rotation[16];
        float rightLegZ = rotation[17];

        if (this.flipLeftWalk.getValue()) leftArmX = -leftArmX;
        if (this.flipRightWalk.getValue()) rightArmX = -rightArmX;
        if (this.flipOther.getValue()) {
            bodyY = -bodyY;
            leftArmX = -leftArmX;
            leftArmY = -leftArmY;
            leftArmZ = -leftArmZ;
            rightArmX = -rightArmX;
            rightArmY = -rightArmY;
            rightArmZ = -rightArmZ;
        }
        int torsoBone = this.findVanillaTorsoBone();

        for (int i = 0; i < this.model.bones.size(); i++) {
            YsmModelData.Bone bone = this.model.bones.get(i);
            String name = bone.name == null ? "" : bone.name;
            boolean underTorso = torsoBone >= 0 && i != torsoBone && this.isDescendantOf(i, torsoBone);
            float childBodyX = underTorso ? bodyX : 0.0f;
            float childBodyY = underTorso ? bodyY : 0.0f;
            float childBodyZ = underTorso ? bodyZ : 0.0f;
            if (i == torsoBone) {
                this.poseRotationX[i] = bone.rotX + bodyX;
                this.poseRotationY[i] = bone.rotY + bodyY;
                this.poseRotationZ[i] = bone.rotZ + bodyZ;
            } else if (name.equals("LeftLeg") || name.equals("LegL")) {
                this.poseRotationX[i] = bone.rotX + leftLegX;
                this.poseRotationY[i] = bone.rotY + leftLegY;
                this.poseRotationZ[i] = bone.rotZ + leftLegZ;
            } else if (name.equals("RightLeg") || name.equals("LegR")) {
                this.poseRotationX[i] = bone.rotX + rightLegX;
                this.poseRotationY[i] = bone.rotY + rightLegY;
                this.poseRotationZ[i] = bone.rotZ + rightLegZ;
            } else if (name.equals("LeftArm") || name.equals("ArmL")) {
                this.poseRotationX[i] = bone.rotX + leftArmX - childBodyX;
                this.poseRotationY[i] = bone.rotY + leftArmY - childBodyY;
                this.poseRotationZ[i] = bone.rotZ + leftArmZ - childBodyZ;
            } else if (name.equals("RightArm") || name.equals("ArmR")) {
                this.poseRotationX[i] = bone.rotX + rightArmX - childBodyX;
                this.poseRotationY[i] = bone.rotY + rightArmY - childBodyY;
                this.poseRotationZ[i] = bone.rotZ + rightArmZ - childBodyZ;
            } else if (name.equals("Head") || name.equals("head")) {
                this.poseRotationX[i] = bone.rotX + headX - childBodyX;
                this.poseRotationY[i] = bone.rotY + headY - childBodyY;
                this.poseRotationZ[i] = bone.rotZ + headZ - childBodyZ;
            }
        }
    }

    private void applyHeadTracking() {
        float[] rotation = VANILLA_BONE_ROTATIONS;
        for (int i = 0; i < this.model.bones.size(); i++) {
            String name = this.model.bones.get(i).name;
            if ("Head".equals(name) || "head".equals(name)) {
                this.poseRotationX[i] -= rotation[0];
                this.poseRotationY[i] -= rotation[1];
                this.poseRotationZ[i] += rotation[2];
            }
        }
    }

    /** 只叠加原版挥手增量；待机/行走由 OpenYSM 动画负责，避免二次施加。 */
    private void applyVanillaSwing(LocalPlayer player, float partialTick) {
        float attack = player.getAttackAnim(partialTick);
        if (attack <= 0.001f) {
            return;
        }
        HumanoidArm mainArm = player.getMainArm();
        InteractionHand swingHand = player.swingingArm == InteractionHand.OFF_HAND
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        HumanoidArm attackArm = swingHand == InteractionHand.MAIN_HAND
                ? mainArm : (mainArm == HumanoidArm.LEFT ? HumanoidArm.RIGHT : HumanoidArm.LEFT);

        float bodyYaw = Mth.sin(Mth.sqrt(attack) * Mth.TWO_PI) * 0.2f;
        if (attackArm == HumanoidArm.LEFT) {
            bodyYaw = -bodyYaw;
        }
        float eased = 1.0f - attack;
        eased *= eased;
        eased *= eased;
        eased = 1.0f - eased;
        float armX = -(Mth.sin(eased * Mth.PI) * 1.2f
                + Mth.sin(attack * Mth.PI) * -(VANILLA_BONE_ROTATIONS[0] - 0.7f) * 0.75f);
        float armY = bodyYaw * 2.0f;
        float armZ = Mth.sin(attack * Mth.PI) * -0.4f;
        int torsoBone = this.findVanillaTorsoBone();

        for (int i = 0; i < this.model.bones.size(); i++) {
            String name = this.model.bones.get(i).name == null
                    ? "" : this.model.bones.get(i).name;
            if (i == torsoBone) {
                this.poseRotationY[i] -= bodyYaw;
                continue;
            }
            boolean leftArm = name.equalsIgnoreCase("LeftArm") || name.equalsIgnoreCase("ArmL");
            boolean rightArm = name.equalsIgnoreCase("RightArm") || name.equalsIgnoreCase("ArmR");
            if (leftArm) {
                this.poseRotationX[i] -= bodyYaw;
            }
            if ((leftArm || rightArm)
                    && (torsoBone < 0 || !this.isDescendantOf(i, torsoBone))) {
                this.poseRotationY[i] -= bodyYaw;
            }
            if (attackArm == HumanoidArm.LEFT ? leftArm : rightArm) {
                this.poseRotationX[i] -= armX;
                this.poseRotationY[i] -= armY;
                this.poseRotationZ[i] += armZ;
            }
        }
    }

    // ===== 过滤 =====

    public int visibleBoneCount() {
        if (this.model == null) {
            return 0;
        }
        String filter = this.boneFilter.getValue();
        boolean exclude = filter.startsWith("!");
        String word = exclude ? filter.substring(1) : filter;
        int count = 0;
        for (int i = 0; i < this.model.bones.size(); i++) {
            if (!this.shouldRenderBone(this.model, i) || !this.matchesFilter(this.model.bones.get(i))) {
                continue;
            }
            if (!word.isEmpty()) {
                String name = this.model.bones.get(i).name;
                boolean match = name != null && name.toLowerCase(Locale.ROOT)
                        .contains(word.toLowerCase(Locale.ROOT));
                if (exclude ? match : !match) {
                    continue;
                }
            }
            count++;
        }
        return count;
    }

    public boolean isActive() {
        return this.isEnabled() && this.model != null && this.visibleBoneCount() > 0;
    }

    private boolean[] drawMask(YsmModelData data) {
        boolean[] draw = new boolean[data.bones.size()];
        for (int i = 0; i < draw.length; i++) {
            YsmModelData.Bone bone = data.bones.get(i);
            // 吉他骨骼：bone2 = 手持，bone3 = 背负，源模块始终跳过。
            boolean guitar = "bone2".equals(bone.name) || "bone3".equals(bone.name);
            draw[i] = this.shouldRenderBone(data, i) && !guitar && this.matchesFilter(bone);
        }
        return draw;
    }

    private boolean shouldRenderBone(YsmModelData data, int index) {
        if (!this.characterOnly.getValue()) {
            return index >= 0 && index < data.bones.size();
        }
        boolean[] visibility = this.characterFilterCache.get(data);
        if (visibility == null || visibility.length != data.bones.size()) {
            visibility = new boolean[data.bones.size()];
            for (int i = 0; i < data.bones.size(); i++) {
                int current = i;
                boolean visible = true;
                Set<Integer> visited = new LinkedHashSet<>();
                while (current >= 0 && current < data.bones.size() && visited.add(current)) {
                    if (isCharacterOnlyExcludedName(data.bones.get(current).name)) {
                        visible = false;
                        break;
                    }
                    current = data.bones.get(current).parentIndex;
                }
                visibility[i] = visible;
            }
            this.characterFilterCache.put(data, visibility);
        }
        return index >= 0 && index < visibility.length && visibility[index];
    }

    private static boolean isCharacterOnlyExcludedName(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        String normalized = normalizeBoneName(name);
        if (normalized.endsWith("locator") || normalized.startsWith("molang")) {
            return true;
        }
        for (String token : CHARACTER_ONLY_AUXILIARY_TOKENS) {
            if (normalized.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesFilter(YsmModelData.Bone bone) {
        String filter = this.boneFilter.getValue();
        if (filter == null || filter.isEmpty()) {
            return true;
        }
        boolean exclude = filter.startsWith("!");
        String word = exclude ? filter.substring(1) : filter;
        boolean match = bone.name != null && bone.name.toLowerCase(Locale.ROOT)
                .contains(word.toLowerCase(Locale.ROOT));
        return exclude ? !match : match;
    }

    private static boolean isHandBone(YsmModelData data, int index, HumanoidArm arm) {
        int current = index;
        String target = arm == HumanoidArm.LEFT ? "left" : "right";
        Set<Integer> visited = new LinkedHashSet<>();
        while (current >= 0 && current < data.bones.size() && visited.add(current)) {
            String name = data.bones.get(current).name == null
                    ? "" : data.bones.get(current).name.toLowerCase(Locale.ROOT);
            if (name.equals(arm == HumanoidArm.LEFT ? "leftarm" : "rightarm")
                    || name.equals(arm == HumanoidArm.LEFT ? "arml" : "armr")) {
                return true;
            }
            current = data.bones.get(current).parentIndex;
        }
        String name = data.bones.get(index).name == null
                ? "" : data.bones.get(index).name.toLowerCase(Locale.ROOT);
        return name.contains(target + "arm") || name.contains(target + "hand")
                || name.contains(target + "forearm");
    }

    // ===== 手持物品 =====

    private void renderHeldItems(LocalPlayer player, PoseStack poseStack,
                                 MultiBufferSource buffers, int packedLight) {
        if (!this.showItem.getValue()) {
            return;
        }
        float itemSize = this.itemScale.getValue().floatValue();
        if (!Float.isFinite(itemSize) || itemSize <= 0.0f) {
            return;
        }
        HumanoidArm mainArm = player.getMainArm();
        HumanoidArm offArm = mainArm == HumanoidArm.RIGHT ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
        this.renderHeldItem(player, player.getMainHandItem(),
                mainArm == HumanoidArm.RIGHT ? "RightHandLocator" : "LeftHandLocator",
                mainArm == HumanoidArm.RIGHT
                        ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                        : ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
                mainArm == HumanoidArm.LEFT, itemSize, poseStack, buffers, packedLight);
        this.renderHeldItem(player, player.getOffhandItem(),
                offArm == HumanoidArm.RIGHT ? "RightHandLocator" : "LeftHandLocator",
                offArm == HumanoidArm.RIGHT
                        ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                        : ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
                offArm == HumanoidArm.LEFT, itemSize, poseStack, buffers, packedLight);
    }

    private void renderHeldItem(LocalPlayer player, ItemStack item, String locatorName,
                                ItemDisplayContext context, boolean leftHand, float itemSize,
                                PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        if (item == null || item.isEmpty()) {
            return;
        }
        int locator = this.findBone(locatorName);
        if (locator < 0) {
            return;
        }
        Matrix4f locatorMatrix = this.computeLocatorGlobal(locator);
        if (locatorMatrix == null) {
            return;
        }
        poseStack.pushPose();
        try {
            poseStack.mulPoseMatrix(locatorMatrix);
            poseStack.translate(0.0d, -0.0625d, -0.1d);
            poseStack.mulPose(Axis.XP.rotationDegrees(-90.0f));
            poseStack.scale(itemSize, itemSize, itemSize);
            mc.gameRenderer.itemInHandRenderer.renderItem(player, item, context,
                    leftHand, poseStack, buffers, packedLight);
        } finally {
            poseStack.popPose();
        }
    }

    /** locator 没有普通骨骼的 pivot 回退平移；此处必须保留完整平移/旋转/缩放链。 */
    private Matrix4f computeLocatorGlobal(int index) {
        if (this.model == null || index < 0 || index >= this.model.bones.size()
                || index >= this.poseGlobal.length) {
            return null;
        }
        YsmModelData.Bone bone = this.model.bones.get(index);
        int parent = bone.parentIndex;
        if (parent >= 0 && parent < this.model.bones.size() && parent < this.poseGlobal.length
                && parent != index) {
            computeGlobal(this.model, parent, this.poseLocal, this.poseGlobal, this.poseComputed);
        }
        Matrix4f locatorLocal = new Matrix4f().identity()
                .translate(-finite(this.posePositionX[index]) / 16.0f,
                        finite(this.posePositionY[index]) / 16.0f,
                        finite(this.posePositionZ[index]) / 16.0f)
                .translate(finite(bone.pivotX) / 16.0f, finite(bone.pivotY) / 16.0f,
                        finite(bone.pivotZ) / 16.0f)
                .rotateZ(finite(this.poseRotationZ[index]))
                .rotateY(finite(this.poseRotationY[index]))
                .rotateX(finite(this.poseRotationX[index]))
                .scale(finiteScale(this.poseScaleX[index]), finiteScale(this.poseScaleY[index]),
                        finiteScale(this.poseScaleZ[index]));
        Matrix4f result = new Matrix4f();
        if (parent >= 0 && parent < this.poseGlobal.length && parent != index
                && isFinite(this.poseGlobal[parent])) {
            result.set(this.poseGlobal[parent]).mul(locatorLocal);
        } else {
            result.set(locatorLocal);
        }
        return isFinite(result) ? result : null;
    }

    private int findBone(String name) {
        if (this.model == null || name == null) {
            return -1;
        }
        Integer exact = this.model.boneIndex.get(name);
        if (exact != null && exact >= 0 && exact < this.model.bones.size()) {
            return exact;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (int i = 0; i < this.model.bones.size(); i++) {
            String boneName = this.model.bones.get(i).name;
            if (boneName != null && boneName.toLowerCase(Locale.ROOT).contains(lower)) {
                return i;
            }
        }
        return -1;
    }
}
