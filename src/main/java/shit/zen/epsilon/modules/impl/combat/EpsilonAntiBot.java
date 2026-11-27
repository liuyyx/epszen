package shit.zen.epsilon.modules.impl.combat;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.SettingVisibility;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.settings.impl.RegistryListSetting;

/**
 * Epsilon Anti Bot ported to OpenZen / 1.20.1.
 *
 * <p>Epsilon's attack hook is replaced by the outgoing {@link ServerboundInteractPacket};
 * the target entity id is read from that packet's single non-static int field
 * (see {@link #INTERACT_ENTITY_ID}), which is the exact value Epsilon received
 * from its AttackEntityEvent. PlayerTickEvent.Post is represented by TickEvent,
 * LevelUpdateEvent by WorldChangeEvent. The four armor lists are
 * {@link RegistryListSetting}{@code <Item>} backed by the full 1.20.1 item registry,
 * matching the source setting type and its resource-id config format.
 */
public class EpsilonAntiBot extends Module {

    public static EpsilonAntiBot INSTANCE;

    private static final int MAX_TRACKED_ENTITIES = 4096;

    /** 1.20.1 has no public accessor for the attack target, so locate it by type, not by name. */
    private static final Field INTERACT_ENTITY_ID = locateInteractEntityId();

    private final Int2IntOpenHashMap invalidGroundVl = new Int2IntOpenHashMap();
    private final IntOpenHashSet notAlwaysInRadiusSet = new IntOpenHashSet();
    private final IntOpenHashSet hitSet = new IntOpenHashSet();
    private final IntOpenHashSet swungSet = new IntOpenHashSet();
    private final IntOpenHashSet crittedSet = new IntOpenHashSet();
    private final IntOpenHashSet attributesSet = new IntOpenHashSet();

    private final ModeSetting mode = new ModeSetting("Mode", "Default", "Advanced") {
        @Override
        public void onChanged(String oldValue, String newValue) {
            resetState();
        }
    };

    private final SettingVisibility advancedDep = () -> mode.is("Advanced");

    private final BooleanSetting literalNpc = new BooleanSetting("Literal NPC", true, advancedDep);
    private final BooleanSetting notInTabList = new BooleanSetting("Not In Tab List", false, advancedDep);

    private final BooleanSetting invalidGround = new BooleanSetting("Invalid Ground", false, advancedDep);
    private final NumberSetting vlToConsiderAsBot = new NumberSetting(
            "VL To Consider As Bot", 10, 1, 50, 1,
            () -> advancedDep.displayable() && invalidGround.getValue());

    private final BooleanSetting alwaysInRadius = new BooleanSetting("Always In Radius", true, advancedDep);
    private final NumberSetting alwaysInRadiusRange = new NumberSetting(
            "Always In Radius Range", 20.0, 5.0, 30.0, 0.5,
            () -> advancedDep.displayable() && alwaysInRadius.getValue());

    private final BooleanSetting age = new BooleanSetting("Age", false, advancedDep);
    private final NumberSetting minimum = new NumberSetting(
            "Minimum", 20, 0, 120, 1,
            () -> advancedDep.displayable() && age.getValue());

    private final BooleanSetting armor = new BooleanSetting("Armor", false, advancedDep);
    private final RegistryListSetting<Item> helmet = new RegistryListSetting<>(
            "Helmet", List.of(), RegistryListSetting.Type.ITEM)
            .withVisibility(() -> advancedDep.displayable() && armor.getValue());
    private final RegistryListSetting<Item> chestplate = new RegistryListSetting<>(
            "Chestplate", List.of(), RegistryListSetting.Type.ITEM)
            .withVisibility(() -> advancedDep.displayable() && armor.getValue());
    private final RegistryListSetting<Item> leggings = new RegistryListSetting<>(
            "Leggings", List.of(), RegistryListSetting.Type.ITEM)
            .withVisibility(() -> advancedDep.displayable() && armor.getValue());
    private final RegistryListSetting<Item> boots = new RegistryListSetting<>(
            "Boots", List.of(), RegistryListSetting.Type.ITEM)
            .withVisibility(() -> advancedDep.displayable() && armor.getValue());

    private final BooleanSetting nameCheck = new BooleanSetting("Name", true, advancedDep);
    private final NumberSetting nameLengthMin = new NumberSetting(
            "Name Length Min", 3, 1, 32, 1,
            () -> advancedDep.displayable() && nameCheck.getValue());
    private final NumberSetting nameLengthMax = new NumberSetting(
            "Name Length Max", 16, 1, 32, 1,
            () -> advancedDep.displayable() && nameCheck.getValue());
    private final BooleanSetting validateVanillaChars = new BooleanSetting(
            "Validate Vanilla Chars", false,
            () -> advancedDep.displayable() && nameCheck.getValue());
    private final BooleanSetting validateCyrillicChars = new BooleanSetting(
            "Validate Cyrillic Chars", false,
            () -> advancedDep.displayable() && nameCheck.getValue());
    private final BooleanSetting validateCjkChars = new BooleanSetting(
            "Validate CJK Chars", false,
            () -> advancedDep.displayable() && nameCheck.getValue());

    private final BooleanSetting noGameMode = new BooleanSetting("No Game Mode", true, advancedDep);
    private final BooleanSetting illegalPitch = new BooleanSetting("Illegal Pitch", true, advancedDep);
    private final BooleanSetting fakeEntityId = new BooleanSetting("Fake Entity ID", true, advancedDep);
    private final BooleanSetting duplicate = new BooleanSetting("Duplicate", false, advancedDep);
    private final BooleanSetting needHit = new BooleanSetting("Need Hit", false, advancedDep);
    private final BooleanSetting illegalHealth = new BooleanSetting("Illegal Health", false, advancedDep);
    private final BooleanSetting swung = new BooleanSetting("Swung", false, advancedDep);
    private final BooleanSetting critted = new BooleanSetting("Critted", false, advancedDep);
    private final BooleanSetting attributes = new BooleanSetting("Attributes", false, advancedDep);
    private final BooleanSetting illegalScale = new BooleanSetting("Illegal Scale", false, advancedDep);

    public EpsilonAntiBot() {
        super("Anti Bot", Category.COMBAT);
        INSTANCE = this;
        mode.setValue("Default");
    }

    private static Field locateInteractEntityId() {
        for (Field field : ServerboundInteractPacket.class.getDeclaredFields()) {
            if (field.getType() == int.class && !Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                return field;
            }
        }
        throw new IllegalStateException("ServerboundInteractPacket entity id field not found");
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetState();
    }

    private void resetState() {
        invalidGroundVl.clear();
        notAlwaysInRadiusSet.clear();
        hitSet.clear();
        swungSet.clear();
        crittedSet.clear();
        attributesSet.clear();
    }

    /** Epsilon's isBot(), kept public so other ported modules can query it. */
    public boolean isBot(Entity entity) {
        if (entity == null || !isEnabled()) return false;
        return mode.is("Default") ? defaultIsBot(entity) : advancedIsBot(entity);
    }

    private boolean defaultIsBot(Entity entity) {
        if (entity == mc.player || !(entity instanceof Player) || mc.player == null) return false;

        ClientPacketListener connection = mc.getConnection();
        return connection == null || !connection.getOnlinePlayerIds().contains(entity.getUUID());
    }

    private boolean advancedIsBot(Entity entity) {
        if (entity == mc.player || !(entity instanceof Player player) || mc.player == null) return false;

        ClientPacketListener connection = mc.getConnection();
        if (connection == null) return false;

        if (literalNpc.getValue() && !connection.getOnlinePlayerIds().contains(player.getUUID())) return true;
        if (notInTabList.getValue() && isMissingFromTabList(connection, player)) return true;
        if (invalidGround.getValue() && hasInvalidGround(player)) return true;
        if (alwaysInRadius.getValue() && !notAlwaysInRadiusSet.contains(player.getId())) return true;
        if (age.getValue() && player.tickCount < minimum.getValue().intValue()) return true;
        if (armor.getValue() && hasDisallowedArmor(player)) return true;
        if (nameCheck.getValue() && isBotName(player)) return true;

        return anyConditionMatched(connection, player);
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        resetState();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (!mode.is("Advanced") || mc.player == null || mc.level == null) return;

        double range = alwaysInRadiusRange.getValue().doubleValue();
        double rangeSquared = range * range;
        for (AbstractClientPlayer player : mc.level.players()) {
            if (player == mc.player) continue;
            if (mc.player.distanceToSqr(player) > rangeSquared) {
                notAlwaysInRadiusSet.add(player.getId());
            }
        }

        pruneTrackedEntities();
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (event.isCancelled()) return;

        Packet<?> raw = event.getPacket();
        if (event.isIncoming()) {
            handleIncoming(raw);
            return;
        }

        if (!mode.is("Advanced")) return;
        if (raw instanceof ServerboundInteractPacket interact) {
            handleAttack(interact);
        }
    }

    private void handleIncoming(Packet<?> raw) {
        if (raw instanceof ClientboundRemoveEntitiesPacket removal) {
            mc.execute(() -> {
                IntIterator iterator = removal.getEntityIds().iterator();
                while (iterator.hasNext()) {
                    int entityId = iterator.nextInt();
                    invalidGroundVl.remove(entityId);
                    notAlwaysInRadiusSet.remove(entityId);
                    hitSet.remove(entityId);
                    swungSet.remove(entityId);
                    crittedSet.remove(entityId);
                    attributesSet.remove(entityId);
                }
            });
            return;
        }

        if (!mode.is("Advanced")) return;

        if (raw instanceof ClientboundMoveEntityPacket movement && movement.hasPosition()) {
            if (!invalidGround.getValue()) return;
            mc.execute(() -> trackInvalidGround(movement));
            return;
        }

        if (raw instanceof ClientboundUpdateAttributesPacket attributePacket) {
            int entityId = attributePacket.getEntityId();
            mc.execute(() -> attributesSet.add(entityId));
            return;
        }

        if (raw instanceof ClientboundAnimatePacket animatePacket) {
            int action = animatePacket.getAction();
            int entityId = animatePacket.getId();
            if (action == ClientboundAnimatePacket.SWING_MAIN_HAND
                    || action == ClientboundAnimatePacket.SWING_OFF_HAND) {
                mc.execute(() -> swungSet.add(entityId));
                return;
            }
            if (action == ClientboundAnimatePacket.CRITICAL_HIT
                    || action == ClientboundAnimatePacket.MAGIC_CRITICAL_HIT) {
                mc.execute(() -> crittedSet.add(entityId));
            }
        }
    }

    /** AttackEntityEvent equivalent: only the ATTACK action contributes to the hit set. */
    private void handleAttack(ServerboundInteractPacket packet) {
        packet.dispatch(new ServerboundInteractPacket.Handler() {
            @Override
            public void onInteraction(InteractionHand hand) {
            }

            @Override
            public void onInteraction(InteractionHand hand, Vec3 pos) {
            }

            @Override
            public void onAttack() {
                try {
                    hitSet.add(INTERACT_ENTITY_ID.getInt(packet));
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("Cannot read attack target entity id", e);
                }
            }
        });
    }

    /** Violations for "on ground but moved on Y", halved whenever the entity leaves the ground. */
    private void trackInvalidGround(ClientboundMoveEntityPacket movement) {
        if (mc.level == null) return;
        Entity entity = movement.getEntity(mc.level);
        if (entity == null) return;

        int entityId = entity.getId();
        int violations = invalidGroundVl.getOrDefault(entityId, 0);
        if (entity.onGround() && entity.yOld != entity.getY()) {
            invalidGroundVl.put(entityId, violations + 1);
        } else if (!entity.onGround() && violations > 0) {
            int reduced = violations / 2;
            if (reduced <= 0) {
                invalidGroundVl.remove(entityId);
            } else {
                invalidGroundVl.put(entityId, reduced);
            }
        }
    }

    private void pruneTrackedEntities() {
        int tracked = hitSet.size() + swungSet.size() + crittedSet.size() + attributesSet.size()
                + notAlwaysInRadiusSet.size() + invalidGroundVl.size();
        if (tracked <= MAX_TRACKED_ENTITIES) return;

        pruneSet(hitSet);
        pruneSet(swungSet);
        pruneSet(crittedSet);
        pruneSet(attributesSet);
        pruneSet(notAlwaysInRadiusSet);

        IntIterator iterator = invalidGroundVl.keySet().iterator();
        while (iterator.hasNext()) {
            if (mc.level.getEntity(iterator.nextInt()) == null) iterator.remove();
        }
    }

    private void pruneSet(IntOpenHashSet set) {
        IntIterator iterator = set.iterator();
        while (iterator.hasNext()) {
            if (mc.level.getEntity(iterator.nextInt()) == null) iterator.remove();
        }
    }

    private boolean hasInvalidGround(Player player) {
        return invalidGroundVl.getOrDefault(player.getId(), 0) >= vlToConsiderAsBot.getValue().intValue();
    }

    /** Empty whitelist means "do not check this slot". */
    private boolean hasDisallowedArmor(Player player) {
        return isDisallowedArmor(player, EquipmentSlot.HEAD, helmet)
                || isDisallowedArmor(player, EquipmentSlot.CHEST, chestplate)
                || isDisallowedArmor(player, EquipmentSlot.LEGS, leggings)
                || isDisallowedArmor(player, EquipmentSlot.FEET, boots);
    }

    private boolean isDisallowedArmor(Player player, EquipmentSlot slot, RegistryListSetting<Item> allowed) {
        if (allowed == null || allowed.isEmpty()) return false;
        Item item = player.getItemBySlot(slot).getItem();
        return item != null && !allowed.contains(item);
    }

    private boolean isBotName(Player player) {
        String name = player.getScoreboardName();
        if (name == null) return false;

        int min = Math.min(nameLengthMin.getValue().intValue(), nameLengthMax.getValue().intValue());
        int max = Math.max(nameLengthMin.getValue().intValue(), nameLengthMax.getValue().intValue());
        if (name.length() < min || name.length() > max) return true;

        boolean vanilla = validateVanillaChars.getValue();
        boolean cyrillic = validateCyrillicChars.getValue();
        boolean cjk = validateCjkChars.getValue();
        if (!vanilla && !cyrillic && !cjk) return false;

        for (int index = 0; index < name.length(); index++) {
            int codePoint = name.codePointAt(index);
            boolean valid = (vanilla && isVanillaChar(codePoint))
                    || (cyrillic && codePoint >= 0x0400 && codePoint <= 0x052F)
                    || (cjk && codePoint >= 0x4E00 && codePoint <= 0x9FA5);
            if (!valid) return true;
            if (Character.charCount(codePoint) == 2) index++;
        }
        return false;
    }

    private static boolean isVanillaChar(int codePoint) {
        return (codePoint >= '0' && codePoint <= '9')
                || (codePoint >= 'a' && codePoint <= 'z')
                || (codePoint >= 'A' && codePoint <= 'Z')
                || codePoint == '_';
    }

    private boolean anyConditionMatched(ClientPacketListener connection, Player player) {
        if (noGameMode.getValue() && isMissingGameMode(connection, player)) return true;
        if (illegalPitch.getValue() && isIllegalPitch(player)) return true;
        if (fakeEntityId.getValue() && isFakeEntityId(player)) return true;
        if (duplicate.getValue() && isDuplicate(connection, player)) return true;
        if (needHit.getValue() && !hitSet.contains(player.getId())) return true;
        if (illegalHealth.getValue() && isIllegalHealth(player)) return true;
        if (swung.getValue() && !swungSet.contains(player.getId())) return true;
        if (critted.getValue() && !crittedSet.contains(player.getId())) return true;
        if (attributes.getValue() && !attributesSet.contains(player.getId())) return true;
        return illegalScale.getValue() && isIllegalScale(player);
    }

    private boolean isMissingFromTabList(ClientPacketListener connection, Player player) {
        UUID uuid = player.getUUID();
        for (PlayerInfo info : connection.getListedOnlinePlayers()) {
            if (info.getProfile().getId().equals(uuid)) return false;
        }
        return true;
    }

    private boolean isMissingGameMode(ClientPacketListener connection, Player player) {
        PlayerInfo info = connection.getPlayerInfo(player.getUUID());
        return info == null || info.getGameMode() == null;
    }

    private boolean isIllegalPitch(Player player) {
        return Math.abs(player.getXRot()) > 90.0f;
    }

    private boolean isFakeEntityId(Player player) {
        return player.getId() < 0 || player.getId() > 1_000_000_000;
    }

    private boolean isDuplicate(ClientPacketListener connection, Player player) {
        String name = player.getScoreboardName();
        if (name == null) return false;
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            if (info.getProfile().getId().equals(player.getUUID())) continue;
            if (name.equals(info.getProfile().getName())) return true;
        }
        return false;
    }

    private boolean isIllegalHealth(Player player) {
        return player.getHealth() > mc.player.getMaxHealth();
    }

    /** 1.20.1 has no SCALE attribute; LivingEntity.getScale() is its direct equivalent. */
    private boolean isIllegalScale(Player player) {
        return player.getScale() != 1.0f;
    }
}
