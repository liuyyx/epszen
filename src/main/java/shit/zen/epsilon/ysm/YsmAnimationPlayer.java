package shit.zen.epsilon.ysm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;

/**
 * Samples the animation tracks embedded in an OpenYSM model into per-bone
 * <em>relative</em> offsets. The caller adds these offsets onto the bound pose,
 * so rotations default to 0, positions to 0 and scales to 1 (unlike the source
 * player, which added rotation offsets into arrays already holding bind-pose
 * values and overwrote position/scale).
 *
 * <p>Port simplifications versus {@code com.github.epsilon.ysm.model.YsmAnimationPlayer}:
 * <ul>
 *   <li>No TACZ / ClayCore / gun controller: those branches and their item
 *       registries are gone, along with the "restore locomotion legs" hack.</li>
 *   <li>No stateful {@code YsmPhysics}: {@code ysm.first_order/second_order}
 *       expressions degrade to their input instead of simulating hair/cloth.
 *       {@code query.time_of_day} is not exposed (no matching 1.20.1 API was
 *       used).</li>
 *   <li>Clip identity is the JSON key, not {@code RawAnimation.name}; several
 *       exports leave that name empty or shared, which previously made every
 *       non-looping action share one clock.</li>
 *   <li>First-person sampling is restricted to the arm/fp_arm animation files
 *       ({@code animType} 2, 4, 11) and never falls back to a body clip.</li>
 *   <li>Airborne locomotion distinguishes {@code fall} (descending) from
 *       {@code jump}; the source treated every airborne tick as jump.</li>
 *   <li>Third-person swing/use clips are sampled here. The source skipped
 *       swings in third person because its renderer applied vanilla hand
 *       swing directly.</li>
 *   <li>Item names are derived from the registry path only; no item tags, use
 *       animations or 26.2-specific item classes are consulted.</li>
 *   <li>Every sampled value, blended value and Molang result is sanitized:
 *       NaN/Infinity fall back to neutral values and near-zero scale becomes 1.</li>
 * </ul>
 *
 * <p>Interpolation modes follow the YSM binary/JSON deserializer:
 * 0 = linear, 1 = step, 2 = catmull-rom.
 */
public final class YsmAnimationPlayer {
    private static final float TRANSITION_TICKS = 2.0f;
    private static final float MIN_SCALE = 1.0e-4f;
    private static final float MAX_VALUE = 1.0e6f;
    private static final Pattern NUMBER = Pattern.compile("[-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)");

    private final Map<String, Clip> clips = new LinkedHashMap<>();
    private final int boneCount;
    private final boolean firstPerson;

    private final float[] rotationX;
    private final float[] rotationY;
    private final float[] rotationZ;
    private final float[] positionX;
    private final float[] positionY;
    private final float[] positionZ;
    private final float[] scaleX;
    private final float[] scaleY;
    private final float[] scaleZ;

    /** Last committed (already blended) offsets; used as the transition source. */
    private final float[] lastRotationX;
    private final float[] lastRotationY;
    private final float[] lastRotationZ;
    private final float[] lastPositionX;
    private final float[] lastPositionY;
    private final float[] lastPositionZ;
    private final float[] lastScaleX;
    private final float[] lastScaleY;
    private final float[] lastScaleZ;

    private final float[] transitionRotationX;
    private final float[] transitionRotationY;
    private final float[] transitionRotationZ;
    private final float[] transitionPositionX;
    private final float[] transitionPositionY;
    private final float[] transitionPositionZ;
    private final float[] transitionScaleX;
    private final float[] transitionScaleY;
    private final float[] transitionScaleZ;

    private final float[] sample = new float[3];
    private final Map<String, Float> molangVars = new HashMap<>();
    private final MolangContext molangContext = new MolangContext();

    private String currentClip = "";
    private float clipStartTick;
    private float transitionStartTick;
    private boolean hasPreviousFrame;
    private String currentActionClip = "";
    private float actionStartTick;
    private boolean actionWasActive;

    public YsmAnimationPlayer(RawYsmModel raw, Map<String, Integer> boneIndex) {
        this(raw, boneIndex, false);
    }

    public YsmAnimationPlayer(RawYsmModel raw, Map<String, Integer> boneIndex, boolean firstPerson) {
        this.firstPerson = firstPerson;
        // The map can contain fewer entries than the bone list (duplicate names);
        // its values are list positions, so allocate by max(index) + 1.
        int maxIndex = -1;
        if (boneIndex != null) {
            for (Integer value : boneIndex.values()) {
                if (value != null) {
                    maxIndex = Math.max(maxIndex, value);
                }
            }
        }
        this.boneCount = Math.max(0, maxIndex + 1);
        this.rotationX = new float[this.boneCount];
        this.rotationY = new float[this.boneCount];
        this.rotationZ = new float[this.boneCount];
        this.positionX = new float[this.boneCount];
        this.positionY = new float[this.boneCount];
        this.positionZ = new float[this.boneCount];
        this.scaleX = ones(this.boneCount);
        this.scaleY = ones(this.boneCount);
        this.scaleZ = ones(this.boneCount);
        this.lastRotationX = new float[this.boneCount];
        this.lastRotationY = new float[this.boneCount];
        this.lastRotationZ = new float[this.boneCount];
        this.lastPositionX = new float[this.boneCount];
        this.lastPositionY = new float[this.boneCount];
        this.lastPositionZ = new float[this.boneCount];
        this.lastScaleX = ones(this.boneCount);
        this.lastScaleY = ones(this.boneCount);
        this.lastScaleZ = ones(this.boneCount);
        this.transitionRotationX = new float[this.boneCount];
        this.transitionRotationY = new float[this.boneCount];
        this.transitionRotationZ = new float[this.boneCount];
        this.transitionPositionX = new float[this.boneCount];
        this.transitionPositionY = new float[this.boneCount];
        this.transitionPositionZ = new float[this.boneCount];
        this.transitionScaleX = ones(this.boneCount);
        this.transitionScaleY = ones(this.boneCount);
        this.transitionScaleZ = ones(this.boneCount);

        if (raw != null && raw.mainEntity != null && raw.mainEntity.animationFiles != null
                && boneIndex != null) {
            for (RawYsmModel.RawAnimationFile file : raw.mainEntity.animationFiles.values()) {
                if (file == null || file.animations == null) {
                    continue;
                }
                // Main-body clips reuse the arm clip names; mixing them makes
                // first-person hands sample a leg/torso pose.
                if (firstPerson && file.animType != 2 && file.animType != 4 && file.animType != 11) {
                    continue;
                }
                for (Map.Entry<String, RawYsmModel.RawAnimation> entry : file.animations.entrySet()) {
                    Clip clip = Clip.build(entry.getKey(), entry.getValue(), boneIndex, this.boneCount);
                    if (clip == null) {
                        continue;
                    }
                    addAlias(entry.getKey(), clip);
                    addAlias(compactAnimationKey(entry.getKey()), clip);
                    addAlias(shortName(entry.getKey()), clip);
                    String declaredName = entry.getValue() == null ? null : entry.getValue().name;
                    if (declaredName != null && !declaredName.isBlank()) {
                        addAlias(declaredName, clip);
                        addAlias(compactAnimationKey(declaredName), clip);
                        addAlias(shortName(declaredName), clip);
                    }
                }
            }
        }
    }

    public boolean hasAnimations() {
        return !this.clips.isEmpty();
    }

    public void reset() {
        this.currentClip = "";
        this.currentActionClip = "";
        this.actionWasActive = false;
        this.hasPreviousFrame = false;
        this.molangVars.clear();
        Arrays.fill(this.lastRotationX, 0.0f);
        Arrays.fill(this.lastRotationY, 0.0f);
        Arrays.fill(this.lastRotationZ, 0.0f);
        Arrays.fill(this.lastPositionX, 0.0f);
        Arrays.fill(this.lastPositionY, 0.0f);
        Arrays.fill(this.lastPositionZ, 0.0f);
        Arrays.fill(this.lastScaleX, 1.0f);
        Arrays.fill(this.lastScaleY, 1.0f);
        Arrays.fill(this.lastScaleZ, 1.0f);
    }

    /**
     * Writes this frame's relative offsets into the supplied arrays and returns
     * whether a clip was sampled. Arrays are assigned (not added to): the caller
     * applies them on top of the bound pose. When this returns {@code false} the
     * arrays are left untouched so the caller can keep its neutral offsets.
     */
    public boolean apply(LocalPlayer player, float partialTick,
                         float[] outRotationX, float[] outRotationY, float[] outRotationZ,
                         float[] outPositionX, float[] outPositionY, float[] outPositionZ,
                         float[] outScaleX, float[] outScaleY, float[] outScaleZ) {
        if (outRotationX == null || outRotationY == null || outRotationZ == null
                || outPositionX == null || outPositionY == null || outPositionZ == null
                || outScaleX == null || outScaleY == null || outScaleZ == null) {
            return false;
        }
        float pt = Float.isFinite(partialTick) ? Math.max(0.0f, Math.min(1.0f, partialTick)) : 0.0f;
        String state = selectState(player, pt);
        Clip clip = firstPerson ? findOptionalClip(state) : findClip(state);
        if (clip == null) {
            return false;
        }
        float nowTick = player == null ? 0.0f : player.tickCount + pt;
        if (!clip.name.equals(this.currentClip)) {
            captureTransitionSource();
            this.currentClip = clip.name;
            this.clipStartTick = nowTick;
            this.transitionStartTick = nowTick;
        }
        clearCurrentPose();
        float elapsed = Math.max(0.0f, nowTick - this.clipStartTick) / 20.0f;
        MolangContext ctx = this.molangContext.begin(player, elapsed);
        clip.sample(elapsed, this.rotationX, this.rotationY, this.rotationZ,
                this.positionX, this.positionY, this.positionZ,
                this.scaleX, this.scaleY, this.scaleZ, this.sample, ctx);
        if (!firstPerson) {
            applyActionAnimation(player, pt, ctx, nowTick);
        }

        float blend = this.hasPreviousFrame
                ? clamp((nowTick - this.transitionStartTick) / TRANSITION_TICKS, 0.0f, 1.0f)
                : 1.0f;
        int count = Math.min(this.boneCount, minLength(outRotationX, outRotationY, outRotationZ,
                outPositionX, outPositionY, outPositionZ, outScaleX, outScaleY, outScaleZ));
        for (int i = 0; i < count; i++) {
            float rx = finite(lerp(this.transitionRotationX[i], this.rotationX[i], blend), 0.0f);
            float ry = finite(lerp(this.transitionRotationY[i], this.rotationY[i], blend), 0.0f);
            float rz = finite(lerp(this.transitionRotationZ[i], this.rotationZ[i], blend), 0.0f);
            float px = finite(lerp(this.transitionPositionX[i], this.positionX[i], blend), 0.0f);
            float py = finite(lerp(this.transitionPositionY[i], this.positionY[i], blend), 0.0f);
            float pz = finite(lerp(this.transitionPositionZ[i], this.positionZ[i], blend), 0.0f);
            float sx = finiteScale(lerp(this.transitionScaleX[i], this.scaleX[i], blend));
            float sy = finiteScale(lerp(this.transitionScaleY[i], this.scaleY[i], blend));
            float sz = finiteScale(lerp(this.transitionScaleZ[i], this.scaleZ[i], blend));

            outRotationX[i] = rx;
            outRotationY[i] = ry;
            outRotationZ[i] = rz;
            outPositionX[i] = px;
            outPositionY[i] = py;
            outPositionZ[i] = pz;
            outScaleX[i] = sx;
            outScaleY[i] = sy;
            outScaleZ[i] = sz;

            this.lastRotationX[i] = rx;
            this.lastRotationY[i] = ry;
            this.lastRotationZ[i] = rz;
            this.lastPositionX[i] = px;
            this.lastPositionY[i] = py;
            this.lastPositionZ[i] = pz;
            this.lastScaleX[i] = sx;
            this.lastScaleY[i] = sy;
            this.lastScaleZ[i] = sz;
        }
        this.hasPreviousFrame = true;
        return true;
    }

    // ------------------------------------------------------------ state logic

    private String selectState(LocalPlayer player, float partialTick) {
        if (player == null) {
            return firstPerson ? "hold_mainhand" : "idle";
        }
        return firstPerson ? selectFirstPersonState(player, partialTick)
                : selectLocomotionState(player, partialTick);
    }

    /** Arm clips: use/swing take priority, otherwise a passive hold clip. */
    private String selectFirstPersonState(LocalPlayer player, float partialTick) {
        InteractionHand hand = InteractionHand.MAIN_HAND;
        if (player.isUsingItem() && player.getUsedItemHand() != null) {
            hand = player.getUsedItemHand();
        } else if (player.swinging || player.getAttackAnim(partialTick) > 0.001f) {
            hand = player.swingingArm == null ? InteractionHand.MAIN_HAND : player.swingingArm;
        }
        ItemStack stack = hand == InteractionHand.MAIN_HAND
                ? player.getMainHandItem() : player.getOffhandItem();
        String prefix = hand == InteractionHand.MAIN_HAND ? "mainhand" : "offhand";
        String suffix = itemSuffix(stack);

        if (player.isUsingItem() && player.getUsedItemHand() == hand) {
            String use = firstClip("use_" + prefix + ":" + suffix,
                    "use_" + prefix + ":empty", "use_" + prefix, "use");
            if (use != null) {
                return use;
            }
        }
        if ((player.swinging || player.getAttackAnim(partialTick) > 0.001f)
                && hand == (player.swingingArm == null ? InteractionHand.MAIN_HAND : player.swingingArm)) {
            String swingPrefix = hand == InteractionHand.MAIN_HAND ? "swing" : "swing_offhand";
            String swing = firstClip(swingPrefix + ":" + suffix,
                    swingPrefix + ":sword", swingPrefix, "swing");
            if (swing != null) {
                return swing;
            }
        }
        return firstClip("hold_" + prefix + ":" + suffix,
                "hold_" + prefix + ":empty", "hold_" + prefix, "hold");
    }

    /** Body clips: locomotion predicates in roughly OpenYSM controller order. */
    private String selectLocomotionState(LocalPlayer player, float partialTick) {
        float movement = Math.abs(player.walkAnimation.speed(partialTick));
        double verticalSpeed = player.getY() - player.yo;
        if (player.isDeadOrDying()) {
            return "death";
        }
        if (player.getPose() == Pose.SPIN_ATTACK) {
            return "riptide";
        }
        if (player.getPose() == Pose.SLEEPING) {
            return "sleep";
        }
        if (player.isSwimming()) {
            return "swim";
        }
        if (player.onClimbable()) {
            if (verticalSpeed > 0.001) {
                return "ladder_up";
            }
            if (verticalSpeed < -0.001) {
                return "ladder_down";
            }
            return "ladder_stillness";
        }
        if (player.getAbilities().flying) {
            return "fly";
        }
        if (player.getPose() == Pose.FALL_FLYING && player.isFallFlying()) {
            return "elytra";
        }
        if (player.isInWater() && !player.onGround()) {
            return "swim_stand";
        }
        if (player.hurtTime > 0) {
            return "attacked";
        }
        if (!player.onGround() && !player.isInWater()) {
            // The source called every airborne tick "jump"; distinguish descent
            // so models containing a fall clip can use it.
            return verticalSpeed < -0.05 ? "fall" : "jump";
        }
        if (player.getPose() == Pose.CROUCHING && movement > 0.05f) {
            return "sneak";
        }
        if (player.getPose() == Pose.CROUCHING) {
            return "sneaking";
        }
        if (player.isSprinting()) {
            return "run";
        }
        if (movement > 0.05f) {
            return "walk";
        }
        return "idle";
    }

    /**
     * Overlays a use/swing clip on the body pose. Each clip has its own clock
     * starting when the predicate turns on; Minecraft clears {@code swinging}
     * before a long YSM play-once clip ends, so a clip already in progress is
     * allowed to finish.
     */
    private void applyActionAnimation(LocalPlayer player, float partialTick,
                                      MolangContext ctx, float nowTick) {
        if (player == null) {
            return;
        }
        Clip action = null;
        if (player.isUsingItem()) {
            boolean mainHand = player.getUsedItemHand() != InteractionHand.OFF_HAND;
            String prefix = mainHand ? "mainhand" : "offhand";
            String suffix = itemSuffix(mainHand ? player.getMainHandItem() : player.getOffhandItem());
            String name = firstClip("use_" + prefix + ":" + suffix, "use_" + prefix,
                    "use", "interact_" + prefix, "interact", "place_" + prefix, "place");
            action = name == null ? null : findOptionalClip(name);
        } else if (player.swinging || player.getAttackAnim(partialTick) > 0.001f) {
            boolean offHand = player.swingingArm == InteractionHand.OFF_HAND;
            String prefix = offHand ? "swing_offhand" : "swing";
            String suffix = itemSuffix(offHand ? player.getOffhandItem() : player.getMainHandItem());
            String name = firstClip(prefix + ":" + suffix, prefix + ":sword", prefix,
                    offHand ? "swing_offhand" : "swing_hand");
            action = name == null ? null : findOptionalClip(name);
        }
        if (action == null && !this.currentActionClip.isEmpty()) {
            Clip continuing = findOptionalClip(this.currentActionClip);
            if (continuing != null && continuing.loopMode != 1
                    && Math.max(0.0f, nowTick - this.actionStartTick) / 20.0f < continuing.length) {
                action = continuing;
            }
        }
        if (action != null) {
            if (!this.actionWasActive || !action.name.equals(this.currentActionClip)) {
                this.currentActionClip = action.name;
                this.actionStartTick = nowTick;
            }
            float elapsed = Math.max(0.0f, nowTick - this.actionStartTick) / 20.0f;
            action.sample(elapsed, this.rotationX, this.rotationY, this.rotationZ,
                    this.positionX, this.positionY, this.positionZ,
                    this.scaleX, this.scaleY, this.scaleZ, this.sample, ctx);
        }
        this.actionWasActive = action != null;
        if (action == null) {
            this.currentActionClip = "";
        }
    }

    // ------------------------------------------------------------ clip lookup

    private void addAlias(String alias, Clip clip) {
        if (alias != null && !alias.isBlank()) {
            this.clips.putIfAbsent(alias, clip);
        }
    }

    private String firstClip(String... names) {
        for (String name : names) {
            if (name != null && findOptionalClip(name) != null) {
                return name;
            }
        }
        return null;
    }

    /** Body clip lookup falls back to any clip so an unlisted state still animates. */
    private Clip findClip(String name) {
        Clip direct = findRawClip(name);
        if (direct != null && !direct.tracks.isEmpty()) {
            return direct;
        }
        for (String alias : locomotionAliases(name)) {
            Clip candidate = findRawClip(alias);
            if (candidate != null && !candidate.tracks.isEmpty()) {
                return candidate;
            }
        }
        if (direct != null) {
            return direct;
        }
        for (String alias : locomotionAliases(name)) {
            Clip candidate = findRawClip(alias);
            if (candidate != null) {
                return candidate;
            }
        }
        return this.clips.isEmpty() ? null : this.clips.values().iterator().next();
    }

    /** First-person lookup never falls back to a body clip. */
    private Clip findOptionalClip(String name) {
        Clip direct = findRawClip(name);
        if (direct != null && !direct.tracks.isEmpty()) {
            return direct;
        }
        for (String alias : locomotionAliases(name)) {
            Clip candidate = findRawClip(alias);
            if (candidate != null && !candidate.tracks.isEmpty()) {
                return candidate;
            }
        }
        return direct;
    }

    private Clip findRawClip(String name) {
        if (name == null) {
            return null;
        }
        Clip clip = this.clips.get(name);
        if (clip != null) {
            return clip;
        }
        clip = this.clips.get(shortName(name));
        if (clip != null) {
            return clip;
        }
        // Controller ids are case-insensitive; exporters are not consistent.
        for (Map.Entry<String, Clip> entry : this.clips.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)
                    || shortName(entry.getKey()).equalsIgnoreCase(shortName(name))) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static List<String> locomotionAliases(String state) {
        if (state == null) {
            return List.of();
        }
        return switch (state.toLowerCase(Locale.ROOT)) {
            case "idle" -> List.of("海边", "静止", "待机");
            case "walk" -> List.of("行走动画", "移动", "走路");
            case "run" -> List.of("跑步动画", "跑步", "奔跑");
            case "jump" -> List.of("跳跃动画", "跳跃", "跳", "fall");
            case "fall", "falling" -> List.of("fall", "下落", "坠落", "jump");
            case "sneak" -> List.of("潜行", "潜行动画");
            case "sneaking" -> List.of("蹲下", "潜行", "蹲下动画");
            case "swim", "swim_stand" -> List.of("游泳", "游泳动画", "爬行");
            case "ladder_up" -> List.of("攀爬", "爬梯");
            case "ladder_down" -> List.of("下梯", "攀爬");
            case "elytra", "elytra_fly" -> List.of("elytra_fly", "elytra", "fly");
            case "riptide" -> List.of("spin_attack", "trident", "riptide");
            case "death" -> List.of("dead", "die", "死亡");
            case "sleep" -> List.of("sleeping", "睡觉", "睡眠");
            default -> List.of();
        };
    }

    /** OpenYSM uses {@code swing$minecraft:mace}; controllers ask for {@code swing:mace}. */
    private static String compactAnimationKey(String name) {
        if (name == null) {
            return null;
        }
        int dollar = name.indexOf('$');
        if (dollar < 0) {
            return null;
        }
        int suffix = name.lastIndexOf(':');
        if (suffix > dollar && suffix + 1 < name.length()) {
            return name.substring(0, dollar) + ":" + name.substring(suffix + 1);
        }
        return name.replace('$', ':');
    }

    private static String shortName(String name) {
        if (name == null) {
            return "";
        }
        int index = Math.max(name.lastIndexOf('.'), name.lastIndexOf(':'));
        return index >= 0 ? name.substring(index + 1) : name;
    }

    /** Registry-path-only item suffix (no item tags or UseAnim dependency). */
    private static String itemSuffix(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "empty";
        }
        try {
            String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().toLowerCase(Locale.ROOT);
            if (path.contains("crossbow")) {
                return "crossbow";
            }
            if (path.equals("bow") || path.endsWith("_bow")) {
                return "bow";
            }
            if (path.contains("shield")) {
                return "shield";
            }
            if (path.contains("spyglass")) {
                return "spyglass";
            }
            if (path.contains("trident") || path.contains("spear")) {
                return "spear";
            }
            if (path.contains("fishing")) {
                return "fishing";
            }
            if (path.contains("mace")) {
                return "mace";
            }
            if (path.contains("sword")) {
                return "sword";
            }
            if (path.contains("pickaxe")) {
                return "pickaxe";
            }
            if (path.contains("shovel")) {
                return "shovel";
            }
            if (path.contains("hoe")) {
                return "hoe";
            }
            if (path.contains("axe")) {
                return "axe";
            }
            if (path.contains("potion") || path.contains("drink")) {
                return "drink";
            }
        } catch (Throwable ignored) {
            // Unregistered/modded items simply get the empty-hand clips.
        }
        return "empty";
    }

    // ------------------------------------------------------------ pose helpers

    private void clearCurrentPose() {
        Arrays.fill(this.rotationX, 0.0f);
        Arrays.fill(this.rotationY, 0.0f);
        Arrays.fill(this.rotationZ, 0.0f);
        Arrays.fill(this.positionX, 0.0f);
        Arrays.fill(this.positionY, 0.0f);
        Arrays.fill(this.positionZ, 0.0f);
        Arrays.fill(this.scaleX, 1.0f);
        Arrays.fill(this.scaleY, 1.0f);
        Arrays.fill(this.scaleZ, 1.0f);
    }

    private void captureTransitionSource() {
        System.arraycopy(this.lastRotationX, 0, this.transitionRotationX, 0, this.boneCount);
        System.arraycopy(this.lastRotationY, 0, this.transitionRotationY, 0, this.boneCount);
        System.arraycopy(this.lastRotationZ, 0, this.transitionRotationZ, 0, this.boneCount);
        System.arraycopy(this.lastPositionX, 0, this.transitionPositionX, 0, this.boneCount);
        System.arraycopy(this.lastPositionY, 0, this.transitionPositionY, 0, this.boneCount);
        System.arraycopy(this.lastPositionZ, 0, this.transitionPositionZ, 0, this.boneCount);
        System.arraycopy(this.lastScaleX, 0, this.transitionScaleX, 0, this.boneCount);
        System.arraycopy(this.lastScaleY, 0, this.transitionScaleY, 0, this.boneCount);
        System.arraycopy(this.lastScaleZ, 0, this.transitionScaleZ, 0, this.boneCount);
    }

    private static int minLength(float[]... arrays) {
        int min = Integer.MAX_VALUE;
        for (float[] array : arrays) {
            min = Math.min(min, array.length);
        }
        return min;
    }

    private static float[] ones(int size) {
        float[] values = new float[size];
        Arrays.fill(values, 1.0f);
        return values;
    }

    private static float lerp(float from, float to, float amount) {
        return from + (to - from) * amount;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float finite(float value, float fallback) {
        if (!Float.isFinite(value)) {
            return fallback;
        }
        return Math.max(-MAX_VALUE, Math.min(MAX_VALUE, value));
    }

    /** Scales must never be zero/NaN or Infinity: a collapsed bone is worse than no animation. */
    private static float finiteScale(float value) {
        float result = finite(value, 1.0f);
        if (Math.abs(result) < MIN_SCALE) {
            return 1.0f;
        }
        return Math.max(-1000.0f, Math.min(1000.0f, result));
    }

    // ------------------------------------------------------------ molang data

    /** Per-frame query variables and the writable variable/temp namespace. */
    private final class MolangContext implements YsmExpression.Context {
        private LocalPlayer player;
        private float animTime;

        private MolangContext begin(LocalPlayer player, float animTime) {
            this.player = player;
            this.animTime = finite(animTime, 0.0f);
            return this;
        }

        @Override
        public float variable(String name) {
            if (name == null) {
                return 0.0f;
            }
            int dot = name.indexOf('.');
            String namespace = dot < 0 ? "" : name.substring(0, dot).toLowerCase(Locale.ROOT);
            String key = dot < 0 ? name : name.substring(dot + 1);
            return switch (namespace) {
                case "q", "query", "c", "context", "" -> query(key);
                case "v", "variable", "t", "temp" -> finite(molangVars.getOrDefault(key, 0.0f), 0.0f);
                case "math" -> key.equalsIgnoreCase("pi") ? (float) Math.PI
                        : key.equalsIgnoreCase("e") ? (float) Math.E : 0.0f;
                default -> 0.0f;
            };
        }

        @Override
        public void setVariable(String name, float value) {
            if (name == null) {
                return;
            }
            int dot = name.indexOf('.');
            molangVars.put(dot < 0 ? name : name.substring(dot + 1), finite(value, 0.0f));
        }

        @Override
        public float function(String name, float[] args) {
            String fn = name == null ? "" : name.toLowerCase(Locale.ROOT);
            if (fn.startsWith("ysm.")) {
                fn = fn.substring(4);
            }
            // No stateful physics simulation in this port. Passing the input
            // through keeps hair/cloth expressions finite and responsive,
            // though it does not reproduce YsmPhysics' damped overshoot.
            if (fn.equals("first_order") || fn.equals("second_order")) {
                return args.length > 1 ? finite(args[1], 0.0f) : 0.0f;
            }
            return 0.0f;
        }

        private float query(String key) {
            LocalPlayer p = this.player;
            String k = key == null ? "" : key.toLowerCase(Locale.ROOT);
            return switch (k) {
                case "anim_time" -> this.animTime;
                case "life_time" -> p == null ? 0.0f : finite(p.tickCount / 20.0f, 0.0f);
                case "delta_time" -> 0.05f;
                case "is_close_eyes" -> isCloseEyes(p) ? 1.0f : 0.0f;
                case "is_sleep", "is_sleeping" -> p != null && p.getPose() == Pose.SLEEPING ? 1.0f : 0.0f;
                case "is_sneak", "is_sneaking" -> p != null && p.onGround()
                        && p.getPose() == Pose.CROUCHING ? 1.0f : 0.0f;
                case "swinging" -> p != null && p.swinging ? 1.0f : 0.0f;
                case "swing_time" -> p == null ? 0.0f : finite(p.swingTime, 0.0f);
                case "attack_time" -> p == null ? 0.0f : finite(p.getAttackAnim(0.0f), 0.0f);
                case "on_ground", "is_on_ground" -> p != null && p.onGround() ? 1.0f : 0.0f;
                case "is_swimming", "swimming" -> p != null && p.isSwimming() ? 1.0f : 0.0f;
                case "is_sprinting" -> p != null && p.isSprinting() ? 1.0f : 0.0f;
                case "is_in_water" -> p != null && p.isInWater() ? 1.0f : 0.0f;
                case "is_falling" -> p != null && !p.onGround() ? 1.0f : 0.0f;
                case "is_fall_flying", "is_elytra_flying" -> p != null && p.isFallFlying() ? 1.0f : 0.0f;
                case "ground_speed" -> p == null ? 0.0f
                        : finite((float) (p.getDeltaMovement().horizontalDistance() * 20.0), 0.0f);
                case "vertical_speed" -> p == null ? 0.0f
                        : finite((float) ((p.getY() - p.yo) * 20.0), 0.0f);
                default -> 0.0f;
            };
        }
    }

    /** Eyes closed for the last 5 ticks of every 90-tick blink cycle. */
    private static boolean isCloseEyes(LocalPlayer player) {
        if (player == null) {
            return false;
        }
        if (player.isSleeping()) {
            return true;
        }
        float phase = (player.tickCount + (Math.abs(player.getUUID().getLeastSignificantBits()) % 10)) % 90.0f;
        return phase > 85.0f && phase < 90.0f;
    }

    // ------------------------------------------------------------ clip model

    private static final class Clip {
        private final String name;
        private final float length;
        private final int loopMode;
        private final List<BoneTrack> tracks;

        private Clip(String name, float length, int loopMode, List<BoneTrack> tracks) {
            this.name = name;
            this.length = length;
            this.loopMode = loopMode;
            this.tracks = tracks;
        }

        private static Clip build(String animationKey, RawYsmModel.RawAnimation raw,
                                  Map<String, Integer> boneIndex, int boneCount) {
            if (raw == null) {
                return null;
            }
            List<BoneTrack> tracks = new ArrayList<>();
            float maxTime = 0.0f;
            if (raw.boneAnimations != null) {
                for (RawYsmModel.RawBoneAnimation bone : raw.boneAnimations) {
                    if (bone == null || bone.boneName == null) {
                        continue;
                    }
                    Integer index = boneIndex.get(bone.boneName);
                    if (index == null || index < 0 || index >= boneCount) {
                        continue;
                    }
                    Curve rotation = Curve.build(bone.rotation);
                    Curve position = Curve.build(bone.position);
                    Curve scale = Curve.build(bone.scale);
                    maxTime = Math.max(maxTime,
                            Math.max(rotation.maxTime(), Math.max(position.maxTime(), scale.maxTime())));
                    tracks.add(new BoneTrack(index, rotation, position, scale));
                }
            }
            float declaredLength = Float.isFinite(raw.length) && raw.length > 0.0f ? raw.length : maxTime;
            // Key is authoritative; RawAnimation.name can be blank or duplicated.
            String name = animationKey == null || animationKey.isBlank()
                    ? (raw.name == null ? "" : raw.name) : animationKey;
            return new Clip(name, Math.max(declaredLength, 0.001f), raw.loopMode, tracks);
        }

        private void sample(float elapsed, float[] rx, float[] ry, float[] rz,
                            float[] px, float[] py, float[] pz,
                            float[] sx, float[] sy, float[] sz, float[] scratch,
                            MolangContext ctx) {
            float time = this.loopMode == 1
                    ? elapsed % this.length : Math.min(elapsed, this.length);
            if (!Float.isFinite(time) || time < 0.0f) {
                time = 0.0f;
            }
            for (BoneTrack track : this.tracks) {
                int i = track.boneIndex;
                if (track.rotation.sample(time, scratch, ctx)) {
                    // OpenYSM exports degrees with X/Y negated for its coordinate system.
                    rx[i] = finite((float) -Math.toRadians(scratch[0]), 0.0f);
                    ry[i] = finite((float) -Math.toRadians(scratch[1]), 0.0f);
                    rz[i] = finite((float) Math.toRadians(scratch[2]), 0.0f);
                }
                if (track.position.sample(time, scratch, ctx)) {
                    px[i] = finite(scratch[0], 0.0f);
                    py[i] = finite(scratch[1], 0.0f);
                    pz[i] = finite(scratch[2], 0.0f);
                }
                if (track.scale.sample(time, scratch, ctx)) {
                    sx[i] = finiteScale(scratch[0]);
                    sy[i] = finiteScale(scratch[1]);
                    sz[i] = finiteScale(scratch[2]);
                }
            }
        }
    }

    private record BoneTrack(int boneIndex, Curve rotation, Curve position, Curve scale) {
    }

    private static final class Curve {
        private static final Curve EMPTY = new Curve(new Keyframe[0]);
        private final Keyframe[] frames;

        private Curve(Keyframe[] frames) {
            this.frames = frames;
        }

        private static Curve build(List<RawYsmModel.RawKeyframe> rawFrames) {
            if (rawFrames == null || rawFrames.isEmpty()) {
                return EMPTY;
            }
            List<Keyframe> sorted = new ArrayList<>(rawFrames.size());
            for (RawYsmModel.RawKeyframe frame : rawFrames) {
                if (frame != null) {
                    sorted.add(new Keyframe(frame));
                }
            }
            if (sorted.isEmpty()) {
                return EMPTY;
            }
            sorted.sort(Comparator.comparingDouble(frame -> frame.time));
            return new Curve(sorted.toArray(new Keyframe[0]));
        }

        private float maxTime() {
            return this.frames.length == 0 ? 0.0f : this.frames[this.frames.length - 1].time;
        }

        private boolean sample(float time, float[] out, MolangContext ctx) {
            if (this.frames.length == 0) {
                return false;
            }
            if (this.frames.length == 1 || time <= this.frames[0].time) {
                this.frames[0].copyPost(out, ctx);
                return true;
            }
            int leftIndex = this.frames.length - 1;
            for (int i = 0; i < this.frames.length - 1; i++) {
                if (time < this.frames[i + 1].time) {
                    leftIndex = i;
                    break;
                }
            }
            if (leftIndex == this.frames.length - 1) {
                this.frames[leftIndex].copyPost(out, ctx);
                return true;
            }
            Keyframe left = this.frames[leftIndex];
            Keyframe right = this.frames[leftIndex + 1];
            float span = Math.max(0.0001f, right.time - left.time);
            float amount = clamp((time - left.time) / span, 0.0f, 1.0f);
            for (int axis = 0; axis < 3; axis++) {
                float a = left.post(axis, ctx);
                float b = right.hasPre ? right.pre(axis, ctx) : right.post(axis, ctx);
                if (left.interpolation == 1) {
                    // Step: hold the outgoing value until the next keyframe.
                    out[axis] = a;
                } else if (left.interpolation == 2) {
                    float p0 = leftIndex > 0 ? this.frames[leftIndex - 1].post(axis, ctx) : a;
                    float p3 = leftIndex + 2 < this.frames.length
                            ? this.frames[leftIndex + 2].post(axis, ctx) : b;
                    float t2 = amount * amount;
                    float t3 = t2 * amount;
                    out[axis] = 0.5f * ((2.0f * a) + (-p0 + b) * amount
                            + (2.0f * p0 - 5.0f * a + 4.0f * b - p3) * t2
                            + (-p0 + 3.0f * a - 3.0f * b + p3) * t3);
                } else {
                    out[axis] = lerp(a, b, amount);
                }
                out[axis] = finite(out[axis], 0.0f);
            }
            return true;
        }
    }

    private static final class Keyframe {
        private final float time;
        private final int interpolation;
        private final Object[] preData = new Object[3];
        private final Object[] postData = new Object[3];
        private final YsmExpression[] preExpression = new YsmExpression[3];
        private final YsmExpression[] postExpression = new YsmExpression[3];
        private final boolean hasPre;

        private Keyframe(RawYsmModel.RawKeyframe raw) {
            this.time = Math.max(0.0f, finite(raw.timestamp, 0.0f));
            this.interpolation = raw.interpolationMode;
            boolean prePresent = raw.hasPre && raw.preData != null && raw.preData.length >= 3;
            this.hasPre = prePresent;
            for (int axis = 0; axis < 3; axis++) {
                Object post = raw.postData != null && axis < raw.postData.length ? raw.postData[axis] : null;
                Object pre = prePresent ? raw.preData[axis] : null;
                this.postData[axis] = post;
                this.preData[axis] = pre;
                this.postExpression[axis] = compile(post);
                this.preExpression[axis] = prePresent ? compile(pre) : null;
            }
        }

        private void copyPost(float[] out, MolangContext ctx) {
            for (int axis = 0; axis < 3; axis++) {
                out[axis] = post(axis, ctx);
            }
        }

        private float pre(int axis, MolangContext ctx) {
            return resolve(this.preData[axis], this.preExpression[axis], ctx);
        }

        private float post(int axis, MolangContext ctx) {
            return resolve(this.postData[axis], this.postExpression[axis], ctx);
        }

        private static YsmExpression compile(Object value) {
            return value instanceof String string ? YsmExpression.compile(string) : null;
        }

        private static float resolve(Object value, YsmExpression expression, MolangContext ctx) {
            if (value instanceof Number number) {
                return finite(number.floatValue(), 0.0f);
            }
            if (value instanceof Boolean bool) {
                return bool ? 1.0f : 0.0f;
            }
            if (value instanceof String string) {
                if (expression != null) {
                    try {
                        return finite(expression.eval(ctx), 0.0f);
                    } catch (Throwable ignored) {
                        // Fall back to the first numeric literal in the expression.
                    }
                }
                return literal(string);
            }
            return 0.0f;
        }

        private static float literal(String expression) {
            if (expression == null) {
                return 0.0f;
            }
            try {
                float parsed = Float.parseFloat(expression.trim());
                if (Float.isFinite(parsed)) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                // Try the embedded numeric literal below.
            }
            Matcher matcher = NUMBER.matcher(expression);
            if (matcher.find()) {
                try {
                    float parsed = Float.parseFloat(matcher.group());
                    if (Float.isFinite(parsed)) {
                        return parsed;
                    }
                } catch (NumberFormatException ignored) {
                    // Fall through to neutral zero.
                }
            }
            return 0.0f;
        }
    }
}
