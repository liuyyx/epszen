package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.LlamaSpit;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.EggItem;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.ExperienceBottleItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.LingeringPotionItem;
import net.minecraft.world.item.SnowballItem;
import net.minecraft.world.item.SplashPotionItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.MultiSelectSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Trajectories module to Minecraft 1.20.1.
 *
 * The 1.20.1 client has no ProjectileSimulator, no data-component based
 * charged crossbow state and no world-border clip helper, so the simulation
 * and the crossbow lookup are written against the 1.20.1 APIs directly.
 */
public class EpsilonTrajectories extends Module {

    public static EpsilonTrajectories INSTANCE;

    private static final double MULTISHOT_OFFSET = Math.toRadians(10.0);

    private static final String[] COLOR_MODES = {
            "Orange", "Orange Fill", "Orange Outline", "Position Fill", "Position Outline",
            "Red", "Green", "Blue", "White"
    };

    private static final Map<String, Color> COLORS = Map.ofEntries(
            Map.entry("Orange", new Color(255, 150, 0, 245)),
            Map.entry("Orange Fill", new Color(255, 150, 0, 45)),
            Map.entry("Orange Outline", new Color(255, 180, 55, 245)),
            Map.entry("Position Fill", new Color(255, 150, 0, 28)),
            Map.entry("Position Outline", new Color(255, 180, 55, 180)),
            Map.entry("Red", new Color(255, 60, 60, 245)),
            Map.entry("Green", new Color(80, 220, 90, 245)),
            Map.entry("Blue", new Color(80, 150, 255, 245)),
            Map.entry("White", new Color(255, 255, 255, 245))
    );

    private final MultiSelectSetting items = new MultiSelectSetting("Items", itemKeys())
            .withDefaults(defaultItemKeys());
    private final BooleanSetting otherPlayers = new BooleanSetting("Other Players", true);
    private final BooleanSetting firedProjectiles = new BooleanSetting("Fired Projectiles", false);
    private final BooleanSetting ignoreWitherSkulls = new BooleanSetting(
            "Ignore Wither Skulls", true, firedProjectiles::getValue);
    private final NumberSetting simulationSteps = new NumberSetting("Simulation Steps", 500, 0, 5000, 25);
    private final NumberSetting ignoreFirstTicks = new NumberSetting("Ignore First Ticks", 3, 0, 20, 1);
    private final ModeSetting lineColor = new ModeSetting("Line Color", COLOR_MODES).withDefault("Orange");
    private final NumberSetting lineWidth = new NumberSetting("Line Width", 2.0, 0.5, 5.0, 0.25);
    private final BooleanSetting impactFill = new BooleanSetting("Impact Fill", true);
    private final BooleanSetting impactOutline = new BooleanSetting("Impact Outline", true);
    private final ModeSetting impactFillColor = new ModeSetting("Impact Fill Color", COLOR_MODES)
            .withDefault("Orange Fill").withVisibility(impactFill::getValue);
    private final ModeSetting impactOutlineColor = new ModeSetting("Impact Outline Color", COLOR_MODES)
            .withDefault("Orange Outline").withVisibility(impactOutline::getValue);
    private final BooleanSetting positionBoxes = new BooleanSetting("Render Position Boxes", false);
    private final NumberSetting positionBoxSize = new NumberSetting(
            "Position Box Size", 0.02, 0.01, 0.1, 0.005, positionBoxes::getValue);
    private final ModeSetting positionFillColor = new ModeSetting("Position Fill Color", COLOR_MODES)
            .withDefault("Position Fill").withVisibility(positionBoxes::getValue);
    private final ModeSetting positionOutlineColor = new ModeSetting("Position Outline Color", COLOR_MODES)
            .withDefault("Position Outline").withVisibility(positionBoxes::getValue);

    public EpsilonTrajectories() {
        super("Trajectories", Category.RENDER);
        INSTANCE = this;
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) return;

        ClientLevel level = mc.level;
        float partialTick = event.partialTick();
        PoseStack poseStack = event.poseStack();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();

        // Snapshot every state this pass mutates so a mid-frame failure cannot
        // leave the renderer in a broken state for subsequent frames.
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevDepthMask = GL11.glGetInteger(GL11.GL_DEPTH_WRITEMASK) != 0;
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        float prevLineWidth = RenderSystem.getShaderLineWidth();
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();

        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        poseStack.pushPose();
        try {
            poseStack.translate(-camera.x, -camera.y, -camera.z);
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);

            for (Player player : level.players()) {
                if (!otherPlayers.getValue() && player != mc.player) continue;

                ItemStack stack = player.getMainHandItem();
                if (!isConfiguredItem(stack)) {
                    stack = player.getOffhandItem();
                    if (!isConfiguredItem(stack)) continue;
                }

                if (stack.getItem() instanceof CrossbowItem) {
                    if (!CrossbowItem.isCharged(stack)) continue;

                    boolean firework = CrossbowItem.containsChargedProjectile(stack, Items.FIREWORK_ROCKET);
                    int piercing = firework ? 0 : EnchantmentLevels.get(stack, net.minecraft.world.item.enchantment.Enchantments.PIERCING);
                    renderCrossbowPath(level, poseStack, player, partialTick, firework, piercing, 0.0);
                    if (EnchantmentLevels.get(stack, net.minecraft.world.item.enchantment.Enchantments.MULTISHOT) > 0) {
                        renderCrossbowPath(level, poseStack, player, partialTick, firework, piercing, MULTISHOT_OFFSET);
                        renderCrossbowPath(level, poseStack, player, partialTick, firework, piercing, -MULTISHOT_OFFSET);
                    }
                    continue;
                }

                Simulator simulator = new Simulator(level);
                if (!simulator.configureHeld(player, stack, 0.0, partialTick, 0)) continue;
                renderPath(poseStack, calculate(simulator, player == mc.player ? ignoreFirstTicks.getValue().intValue() : 0, null), partialTick);
            }

            if (firedProjectiles.getValue()) {
                for (Entity entity : level.entitiesForRendering()) {
                    if (!(entity instanceof Projectile projectile)) continue;
                    if (ignoreWitherSkulls.getValue() && projectile instanceof net.minecraft.world.entity.projectile.WitherSkull) continue;
                    if (projectile instanceof ThrownTrident && projectile.noPhysics) continue;
                    Simulator simulator = new Simulator(level);
                    if (!simulator.configureFired(projectile)) continue;
                    renderPath(poseStack, calculate(simulator, 0, projectile.getPosition(partialTick)), partialTick);
                }
            }
        } finally {
            if (builder.building()) {
                builder.end().release();
            }
            RenderSystem.setShaderColor(
                    prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.lineWidth(prevLineWidth);
            RenderSystem.depthMask(prevDepthMask);
            if (prevDepthTest) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            if (prevCull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(
                    prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            poseStack.popPose();
        }
    }

    private void renderCrossbowPath(Level level, PoseStack poseStack, Player player, float partialTick,
                                    boolean firework, int piercing, double angle) {
        Simulator simulator = new Simulator(level);
        simulator.configureCrossbow(player, firework, angle, partialTick, piercing);
        renderPath(poseStack, calculate(simulator, player == mc.player ? ignoreFirstTicks.getValue().intValue() : 0, null), partialTick);
    }

    private Path calculate(Simulator simulator, int ignoredTicks, Vec3 renderedStart) {
        List<Vec3> points = new ArrayList<>();
        points.add(renderedStart != null ? renderedStart : simulator.position());
        BlockHitResult blockHit = null;
        List<Entity> entityHits = new ArrayList<>();
        int configured = simulationSteps.getValue().intValue();
        // 0 must not mean "unlimited" on the render thread: 2^31 iterations
        // and an unbounded point list would freeze the game and exhaust memory.
        int limit = Math.max(1, Math.min(configured <= 0 ? 5000 : configured, 5000));

        for (int i = 0; i < limit; i++) {
            Step step = simulator.tick();
            points.add(step.position());
            if (step.hit() instanceof BlockHitResult hit) blockHit = hit;
            else if (step.hit() instanceof EntityHitResult hit && !entityHits.contains(hit.getEntity())) {
                entityHits.add(hit.getEntity());
            }
            if (step.stop()) break;
        }

        int start = Mth.clamp(points.size() - 2, 0, ignoredTicks);
        return new Path(points, start, blockHit, entityHits);
    }

    private void renderPath(PoseStack poseStack, Path path, float partialTick) {
        if (path.points().size() < 2) return;

        Color line = color(lineColor);
        float width = lineWidth.getValue().floatValue();
        EpsilonRenderLines.path(poseStack, path.points(), path.start(), line, width);

        if (positionBoxes.getValue()) {
            double size = Math.max(0.0, positionBoxSize.getValue().doubleValue());
            Color fill = color(positionFillColor);
            Color outline = color(positionOutlineColor);
            for (int i = path.start() + 1; i < path.points().size(); i++) {
                Vec3 point = path.points().get(i);
                AABB box = new AABB(
                        point.x - size, point.y - size, point.z - size,
                        point.x + size, point.y + size, point.z + size);
                RenderUtil.drawFilledColoredBox(box, poseStack, fill, fill);
                EpsilonRenderLines.boxOutline(poseStack, box, outline, Math.min(width, 1.5f));
            }
        }

        if (path.blockHit() != null) {
            BlockHitResult hit = path.blockHit();
            Vec3 point = hit.getLocation();
            DirectionAxis axis = DirectionAxis.from(hit.getDirection());
            double radius = 0.25;
            double depth = 0.002;
            AABB box;
            if (axis == DirectionAxis.Y) {
                box = new AABB(point.x - radius, point.y - depth, point.z - radius,
                        point.x + radius, point.y + depth, point.z + radius);
            } else if (axis == DirectionAxis.Z) {
                box = new AABB(point.x - radius, point.y - radius, point.z - depth,
                        point.x + radius, point.y + radius, point.z + depth);
            } else {
                box = new AABB(point.x - depth, point.y - radius, point.z - radius,
                        point.x + depth, point.y + radius, point.z + radius);
            }
            if (impactFill.getValue()) {
                EpsilonRenderLines.faceFill(poseStack, box, hit.getDirection(), color(impactFillColor));
            }
            if (impactOutline.getValue()) {
                EpsilonRenderLines.faceOutline(poseStack, box, hit.getDirection(),
                        color(impactOutlineColor), width);
            }
        }

        if (impactFill.getValue() || impactOutline.getValue()) {
            for (Entity entity : path.entityHits()) {
                Vec3 offset = entity.getPosition(partialTick).subtract(entity.position());
                AABB box = entity.getBoundingBox().move(offset);
                if (impactFill.getValue()) {
                    Color fill = color(impactFillColor);
                    RenderUtil.drawFilledColoredBox(box, poseStack, fill, fill);
                }
                if (impactOutline.getValue()) {
                    Color outline = color(impactOutlineColor);
                    EpsilonRenderLines.boxOutline(poseStack, box, outline, width);
                }
            }
        }
    }

    private boolean isConfiguredItem(ItemStack stack) {
        return !stack.isEmpty() && items.isSelected(itemKey(stack.getItem()));
    }

    private static Color color(ModeSetting setting) {
        Color preset = COLORS.get(setting.getValue());
        return preset != null ? preset : COLORS.get("Orange");
    }

    private static String[] itemKeys() {
        List<String> keys = new ArrayList<>();
        for (Item item : supportedItems()) keys.add(itemKey(item));
        return keys.toArray(new String[0]);
    }

    private static String[] defaultItemKeys() {
        return new String[]{
                itemKey(Items.BOW), itemKey(Items.CROSSBOW), itemKey(Items.TRIDENT),
                itemKey(Items.FISHING_ROD), itemKey(Items.SNOWBALL), itemKey(Items.EGG),
                itemKey(Items.ENDER_PEARL), itemKey(Items.EXPERIENCE_BOTTLE),
                itemKey(Items.SPLASH_POTION), itemKey(Items.LINGERING_POTION)
        };
    }

    private static String itemKey(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).getPath();
    }

    private static List<Item> supportedItems() {
        return List.of(
                Items.BOW, Items.CROSSBOW, Items.TRIDENT, Items.FISHING_ROD,
                Items.SNOWBALL, Items.EGG, Items.ENDER_PEARL, Items.EXPERIENCE_BOTTLE,
                Items.SPLASH_POTION, Items.LINGERING_POTION
        );
    }

    private enum DirectionAxis { X, Y, Z;

        private static DirectionAxis from(net.minecraft.core.Direction direction) {
            return switch (direction.getAxis()) {
                case X -> X;
                case Y -> Y;
                case Z -> Z;
            };
        }
    }

    private enum UpdateOrder { GRAVITY_DRAG_POSITION, POSITION_DRAG_GRAVITY, GRAVITY_POSITION_DRAG }

    private record MotionData(double power, double roll, double gravity, double airDrag, double waterDrag,
                              EntityType<?> entityType, UpdateOrder updateOrder) {
        private MotionData withPower(double power) {
            return new MotionData(power, roll, gravity, airDrag, waterDrag, entityType, updateOrder);
        }
    }

    private record Step(Vec3 position, HitResult hit, boolean stop) {
    }

    private record Path(List<Vec3> points, int start, BlockHitResult blockHit, List<Entity> entityHits) {
    }

    /** 1.20.1 re-implementation of Epsilon's ProjectileSimulator. */
    private static final class Simulator {
        private static final MotionData EGG = throwable(1.5, 0.0, 0.03, EntityType.EGG);
        private static final MotionData ENDER_PEARL = throwable(1.5, 0.0, 0.03, EntityType.ENDER_PEARL);
        private static final MotionData SNOWBALL = throwable(1.5, 0.0, 0.03, EntityType.SNOWBALL);
        private static final MotionData EXPERIENCE_BOTTLE = throwable(0.7, -20.0, 0.07, EntityType.EXPERIENCE_BOTTLE);
        private static final MotionData LINGERING_POTION = throwable(0.5, -20.0, 0.05, EntityType.POTION);
        private static final MotionData SPLASH_POTION = throwable(0.5, -20.0, 0.05, EntityType.POTION);
        private static final MotionData EXPLOSIVE = new MotionData(
                0.0, 0.0, 0.0, 1.0, 1.0, EntityType.FIREBALL, UpdateOrder.GRAVITY_DRAG_POSITION);
        private static final MotionData ARROW = new MotionData(
                0.0, 0.0, 0.05, 0.99, 0.6, EntityType.ARROW, UpdateOrder.POSITION_DRAG_GRAVITY);
        private static final MotionData TRIDENT = new MotionData(
                2.5, 0.0, 0.05, 0.99, 0.99, EntityType.TRIDENT, UpdateOrder.POSITION_DRAG_GRAVITY);
        private static final MotionData LLAMA_SPIT = new MotionData(
                0.0, 0.0, 0.06, 0.99, 0.0, EntityType.LLAMA_SPIT, UpdateOrder.POSITION_DRAG_GRAVITY);
        private static final MotionData FIREWORK = new MotionData(
                0.0, 0.0, 0.0, 1.0, 1.0, EntityType.FIREWORK_ROCKET, UpdateOrder.GRAVITY_POSITION_DRAG);
        private static final MotionData FISHING_BOBBER = new MotionData(
                0.0, 0.0, 0.03, 0.92, 0.0, EntityType.FISHING_BOBBER, UpdateOrder.GRAVITY_POSITION_DRAG);

        private final Level level;
        private final BlockPos.MutableBlockPos blockPos = new BlockPos.MutableBlockPos();

        private Vec3 position = Vec3.ZERO;
        private Vec3 velocity = Vec3.ZERO;
        private Entity collisionSource;
        private Entity ignoredEntity;
        private EntityDimensions dimensions;
        private MotionData motion;
        private boolean inWater;
        private int ticks;
        private int pierceLevel;
        private final Set<Entity> piercedEntities = new HashSet<>();

        private Simulator(Level level) {
            this.level = level;
        }

        private Vec3 position() {
            return position;
        }

        private boolean configureHeld(Entity user, ItemStack stack, double angleOffset, float partialTick, int piercing) {
            Item item = stack.getItem();
            MotionData data;
            if (item instanceof BowItem) {
                if (!(user instanceof LivingEntity living)) return false;
                float charge = BowItem.getPowerForTime(living.getTicksUsingItem());
                if (charge <= 0.1F) {
                    if (user instanceof Player player && player.isLocalPlayer()) charge = 1.0F;
                    else return false;
                }
                data = ARROW.withPower(charge * 3.0);
            } else if (item instanceof CrossbowItem) {
                // The caller supplies the charged projectile's exact motion data.
                return false;
            } else if (item instanceof FishingRodItem) {
                configureFishing(user, partialTick);
                return true;
            } else if (item instanceof TridentItem) {
                data = TRIDENT;
            } else if (item instanceof SnowballItem) {
                data = SNOWBALL;
            } else if (item instanceof EggItem) {
                data = EGG;
            } else if (item instanceof EnderpearlItem) {
                data = ENDER_PEARL;
            } else if (item instanceof ExperienceBottleItem) {
                data = EXPERIENCE_BOTTLE;
            } else if (item instanceof SplashPotionItem) {
                data = SPLASH_POTION;
            } else if (item instanceof LingeringPotionItem) {
                data = LINGERING_POTION;
            } else {
                return false;
            }

            configureShot(user, angleOffset, partialTick, data, piercing);
            return true;
        }

        private void configureCrossbow(Entity user, boolean firework, double angleOffset, float partialTick, int piercing) {
            MotionData data = firework ? FIREWORK.withPower(1.6) : ARROW.withPower(3.15);
            configureShot(user, angleOffset, partialTick, data, firework ? 0 : piercing);
        }

        private boolean configureFired(Projectile projectile) {
            MotionData data;
            if (projectile instanceof ThrownTrident) data = TRIDENT;
            else if (projectile instanceof AbstractArrow) data = ARROW;
            else if (projectile instanceof ThrownEnderpearl) data = ENDER_PEARL;
            else if (projectile instanceof ThrownExperienceBottle) data = EXPERIENCE_BOTTLE;
            else if (projectile instanceof ThrownPotion) data = SPLASH_POTION;
            else if (projectile instanceof AbstractHurtingProjectile) data = EXPLOSIVE;
            else if (projectile instanceof LlamaSpit) data = LLAMA_SPIT;
            else if (projectile instanceof FishingHook) data = FISHING_BOBBER;
            else if (projectile instanceof ThrowableProjectile) data = SNOWBALL;
            else return false;

            position = projectile.position();
            velocity = projectile.getDeltaMovement();
            collisionSource = projectile;
            ignoredEntity = projectile.getOwner();
            setMotion(data, projectile.tickCount, 0, projectile.isInWater());
            dimensions = projectile.getDimensions(projectile.getPose());
            if (projectile.isNoGravity()) {
                motion = new MotionData(data.power(), data.roll(), 0.0, data.airDrag(), data.waterDrag(),
                        data.entityType(), data.updateOrder());
            }
            return velocity.lengthSqr() > 1.0E-8;
        }

        private Step tick() {
            Vec3 previous = position;
            ticks++;

            switch (motion.updateOrder()) {
                case GRAVITY_DRAG_POSITION -> {
                    velocity = velocity.add(0.0, -motion.gravity(), 0.0)
                            .scale(inWater ? motion.waterDrag() : motion.airDrag());
                    position = position.add(velocity);
                    updateWaterState();
                }
                case POSITION_DRAG_GRAVITY -> {
                    position = position.add(velocity);
                    velocity = velocity.scale(inWater ? motion.waterDrag() : motion.airDrag())
                            .add(0.0, -motion.gravity(), 0.0);
                    updateWaterState();
                }
                case GRAVITY_POSITION_DRAG -> {
                    updateWaterState();
                    velocity = velocity.add(0.0, -motion.gravity(), 0.0);
                    position = position.add(velocity);
                    velocity = velocity.scale(inWater ? motion.waterDrag() : motion.airDrag());
                }
            }

            if (position.y < level.getMinBuildHeight()
                    || !level.hasChunk(SectionPos.posToSectionCoord(position.x), SectionPos.posToSectionCoord(position.z))) {
                return new Step(position, null, true);
            }

            HitResult hit = findCollision(previous, position);
            if (hit.getType() == HitResult.Type.MISS) return new Step(position, null, false);

            position = hit.getLocation();
            if (hit instanceof EntityHitResult && pierceLevel > 0) {
                piercedEntities.add(((EntityHitResult) hit).getEntity());
                pierceLevel--;
                return new Step(position, hit, false);
            }
            return new Step(position, hit, true);
        }

        private void configureShot(Entity user, double angleOffset, float partialTick, MotionData data, int piercing) {
            position = user.getPosition(partialTick).add(0.0, user.getEyeHeight(user.getPose()) - 0.1, 0.0);
            double yaw = Math.toRadians(Mth.lerp(partialTick, user.yRotO, user.getYRot()));
            double pitch = Math.toRadians(Mth.lerp(partialTick, user.xRotO, user.getXRot()) + data.roll());
            Vec3 direction = new Vec3(
                    -Math.sin(yaw) * Math.cos(pitch),
                    -Math.sin(pitch),
                    Math.cos(yaw) * Math.cos(pitch));

            if (angleOffset != 0.0) {
                Vec3 axis = user.getUpVector(partialTick).normalize();
                double cos = Math.cos(angleOffset);
                double sin = Math.sin(angleOffset);
                direction = direction.scale(cos)
                        .add(axis.cross(direction).scale(sin))
                        .add(axis.scale(axis.dot(direction) * (1.0 - cos)));
            }

            velocity = direction.normalize().scale(data.power());
            collisionSource = user;
            ignoredEntity = user;
            setMotion(data, 0, piercing, false);
        }

        private void configureFishing(Entity user, float partialTick) {
            double yaw = Math.toRadians(Mth.lerp(partialTick, user.yRotO, user.getYRot()));
            double pitch = Math.toRadians(Mth.lerp(partialTick, user.xRotO, user.getXRot()));
            double yawCos = Math.cos(-yaw - Math.PI);
            double yawSin = Math.sin(-yaw - Math.PI);
            double pitchCos = -Math.cos(-pitch);
            double pitchSin = Math.sin(-pitch);

            position = user.getPosition(partialTick)
                    .subtract(yawSin * 0.3, 0.0, yawCos * 0.3)
                    .add(0.0, user.getEyeHeight(user.getPose()), 0.0);
            velocity = new Vec3(-yawSin, Mth.clamp(-(pitchSin / pitchCos), -5.0, 5.0), -yawCos);
            double length = velocity.length();
            velocity = velocity.scale(0.6 / length + 0.5);
            collisionSource = user;
            ignoredEntity = user;
            setMotion(FISHING_BOBBER, 0, 0, false);
        }

        private void setMotion(MotionData data, int ticks, int piercing, boolean inWater) {
            motion = data;
            dimensions = data.entityType().getDimensions();
            this.ticks = ticks;
            pierceLevel = piercing;
            this.inWater = inWater;
            piercedEntities.clear();
        }

        private HitResult findCollision(Vec3 from, Vec3 to) {
            ClipContext.Fluid fluid = motion.waterDrag() == 0.0 ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE;
            HitResult blockHit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, fluid, collisionSource));
            Vec3 clippedTo = blockHit.getType() == HitResult.Type.MISS ? to : blockHit.getLocation();
            Vec3 delta = clippedTo.subtract(from);
            AABB search = dimensions.makeBoundingBox(from).expandTowards(delta).inflate(1.0);
            EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(level, collisionSource, from, clippedTo, search,
                    entity -> entity != ignoredEntity && !piercedEntities.contains(entity) && !entity.isSpectator()
                            && entity.isAlive() && entity.isPickable(),
                    Mth.clamp((ticks - 2) / 20.0F, 0.0F, 0.3F));
            return entityHit != null ? entityHit : blockHit;
        }

        private void updateWaterState() {
            AABB box = dimensions.makeBoundingBox(position).deflate(0.001);
            int minX = Mth.floor(box.minX);
            int maxX = Mth.ceil(box.maxX);
            int minY = Mth.floor(box.minY);
            int maxY = Mth.ceil(box.maxY);
            int minZ = Mth.floor(box.minZ);
            int maxZ = Mth.ceil(box.maxZ);

            for (int x = minX; x < maxX; x++) {
                for (int y = minY; y < maxY; y++) {
                    for (int z = minZ; z < maxZ; z++) {
                        blockPos.set(x, y, z);
                        FluidState state = level.getFluidState(blockPos);
                        if (state.is(FluidTags.WATER) && y + state.getHeight(level, blockPos) >= box.minY) {
                            inWater = true;
                            return;
                        }
                    }
                }
            }
            inWater = false;
        }

        private static MotionData throwable(double power, double roll, double gravity, EntityType<?> type) {
            return new MotionData(power, roll, gravity, 0.99, 0.8, type, UpdateOrder.GRAVITY_DRAG_POSITION);
        }
    }

    /** 1.20.1 replacement for Epsilon's EnchantmentUtils helper. */
    private static final class EnchantmentLevels {
        private static int get(ItemStack stack, net.minecraft.world.item.enchantment.Enchantment enchantment) {
            return net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack);
        }
    }
}
