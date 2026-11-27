package shit.zen.manager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.event.impl.KeyEvent;
import shit.zen.exception.ModuleNotFoundException;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.event.EventTarget;
import shit.zen.epsilon.modules.impl.combat.EpsilonAimBot;
import shit.zen.epsilon.modules.impl.combat.EpsilonAnchorBlast;
import shit.zen.epsilon.modules.impl.combat.EpsilonAntiBot;
import shit.zen.epsilon.modules.impl.combat.EpsilonAutoClicker;
import shit.zen.epsilon.modules.impl.combat.EpsilonAutoDtap;
import shit.zen.epsilon.modules.impl.combat.EpsilonAutoHitCrystal;
import shit.zen.epsilon.modules.impl.combat.EpsilonAutoMend;
import shit.zen.epsilon.modules.impl.combat.EpsilonAutoThrow;
import shit.zen.epsilon.modules.impl.combat.EpsilonAutoTotem;
import shit.zen.epsilon.modules.impl.combat.EpsilonAutoWeapon;
import shit.zen.epsilon.modules.impl.combat.EpsilonBacktrack;
import shit.zen.epsilon.modules.impl.combat.EpsilonCriticals;
import shit.zen.epsilon.modules.impl.combat.EpsilonCrystalAura;
import shit.zen.epsilon.modules.impl.combat.EpsilonCrystalBlocker;
import shit.zen.epsilon.modules.impl.combat.EpsilonDoubleAnchor;
import shit.zen.epsilon.modules.impl.combat.EpsilonElytraCombat;
import shit.zen.epsilon.modules.impl.combat.EpsilonFakeLag;
import shit.zen.epsilon.modules.impl.combat.EpsilonFeetTrap;
import shit.zen.epsilon.modules.impl.combat.EpsilonHoverTotem;
import shit.zen.epsilon.modules.impl.combat.EpsilonKeyPearl;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.epsilon.modules.impl.combat.EpsilonMaceAura;
import shit.zen.epsilon.modules.impl.combat.EpsilonMultiAura;
import shit.zen.epsilon.modules.impl.combat.EpsilonPacketMine;
import shit.zen.epsilon.modules.impl.combat.EpsilonSafeAnchor;
import shit.zen.epsilon.modules.impl.combat.EpsilonSafeCrystal;
import shit.zen.epsilon.modules.impl.combat.EpsilonSilentAim;
import shit.zen.epsilon.modules.impl.combat.EpsilonSpearKill;
import shit.zen.epsilon.modules.impl.combat.EpsilonTriggerBot;
import shit.zen.epsilon.modules.impl.combat.EpsilonZealotCrystalPlus;
import shit.zen.epsilon.modules.impl.player.EpsilonAutoArmor;
import shit.zen.epsilon.modules.impl.player.EpsilonAutoBan;
import shit.zen.epsilon.modules.impl.player.EpsilonAutoCrossbowRelease;
import shit.zen.epsilon.modules.impl.player.EpsilonAutoFirework;
import shit.zen.epsilon.modules.impl.player.EpsilonAutoKouZi;
import shit.zen.epsilon.modules.impl.player.EpsilonAutoMLG;
import shit.zen.epsilon.modules.impl.player.EpsilonAutoQueue;
import shit.zen.epsilon.modules.impl.player.EpsilonAutoTool;
import shit.zen.epsilon.modules.impl.player.EpsilonBedNuker;
import shit.zen.epsilon.modules.impl.player.EpsilonBreakCooldown;
import shit.zen.epsilon.modules.impl.player.EpsilonChestAura;
import shit.zen.epsilon.modules.impl.player.EpsilonDisabler;
import shit.zen.epsilon.modules.impl.player.EpsilonElytraSwap;
import shit.zen.epsilon.modules.impl.player.EpsilonFakePlayer;
import shit.zen.epsilon.modules.impl.player.EpsilonGhostHand;
import shit.zen.epsilon.modules.impl.player.EpsilonInputDisabler;
import shit.zen.epsilon.modules.impl.player.EpsilonInvManager;
import shit.zen.epsilon.modules.impl.player.EpsilonJumpCooldown;
import shit.zen.epsilon.modules.impl.player.EpsilonKeyFriend;
import shit.zen.epsilon.modules.impl.player.EpsilonMultiTask;
import shit.zen.epsilon.modules.impl.player.EpsilonNoFall;
import shit.zen.epsilon.modules.impl.player.EpsilonNoRotate;
import shit.zen.epsilon.modules.impl.player.EpsilonPacketEat;
import shit.zen.epsilon.modules.impl.player.EpsilonPlayerAlarms;
import shit.zen.epsilon.modules.impl.player.EpsilonSoundFX;
import shit.zen.epsilon.modules.impl.player.EpsilonStealer;
import shit.zen.epsilon.modules.impl.player.EpsilonTimer;
import shit.zen.epsilon.modules.impl.player.EpsilonUseCooldown;
import shit.zen.epsilon.modules.impl.movement.EpsilonAutoBuild;
import shit.zen.epsilon.modules.impl.movement.EpsilonAutoMap;
import shit.zen.epsilon.modules.impl.movement.EpsilonAutoSprint;
import shit.zen.epsilon.modules.impl.movement.EpsilonBlink;
import shit.zen.epsilon.modules.impl.movement.EpsilonDolphin;
import shit.zen.epsilon.modules.impl.movement.EpsilonEagle;
import shit.zen.epsilon.modules.impl.movement.EpsilonElytraFly;
import shit.zen.epsilon.modules.impl.movement.EpsilonElytraGrimAccelerate;
import shit.zen.epsilon.modules.impl.movement.EpsilonFlight;
import shit.zen.epsilon.modules.impl.movement.EpsilonGUIMove;
import shit.zen.epsilon.modules.impl.movement.EpsilonGreatWall;
import shit.zen.epsilon.modules.impl.movement.EpsilonHoleSnap;
import shit.zen.epsilon.modules.impl.movement.EpsilonJumpReset;
import shit.zen.epsilon.modules.impl.movement.EpsilonKeepSprint;
import shit.zen.epsilon.modules.impl.movement.EpsilonMovementFix;
import shit.zen.epsilon.modules.impl.movement.EpsilonNoSlowdown;
import shit.zen.epsilon.modules.impl.movement.EpsilonPhase;
import shit.zen.epsilon.modules.impl.movement.EpsilonReverseStep;
import shit.zen.epsilon.modules.impl.movement.EpsilonScaffold;
import shit.zen.epsilon.modules.impl.movement.EpsilonSafeWalk;
import shit.zen.epsilon.modules.impl.movement.EpsilonSpeed;
import shit.zen.epsilon.modules.impl.movement.EpsilonStep;
import shit.zen.epsilon.modules.impl.movement.EpsilonStrafe;
import shit.zen.epsilon.modules.impl.movement.EpsilonStuck;
import shit.zen.epsilon.modules.impl.movement.EpsilonTargetStrafe;
import shit.zen.epsilon.modules.impl.movement.EpsilonTelly;
import shit.zen.epsilon.modules.impl.movement.EpsilonVelocity;
import shit.zen.epsilon.modules.impl.render.EpsilonAntiAlias;
import shit.zen.epsilon.modules.impl.render.EpsilonAspectRatio;
import shit.zen.epsilon.modules.impl.render.EpsilonBetterChat;
import shit.zen.epsilon.modules.impl.render.EpsilonBetterScoreboard;
import shit.zen.epsilon.modules.impl.render.EpsilonBlockESP;
import shit.zen.epsilon.modules.impl.render.EpsilonBlockHighlight;
import shit.zen.epsilon.modules.impl.render.EpsilonChams;
import shit.zen.epsilon.modules.impl.render.EpsilonCameraClip;
import shit.zen.epsilon.modules.impl.render.EpsilonCrystalChams;
import shit.zen.epsilon.modules.impl.render.EpsilonCustomSky;
import shit.zen.epsilon.modules.impl.render.EpsilonDerp;
import shit.zen.epsilon.modules.impl.render.EpsilonESP2D;
import shit.zen.epsilon.modules.impl.render.EpsilonFilter;
import shit.zen.epsilon.modules.impl.render.EpsilonFreeCamera;
import shit.zen.epsilon.modules.impl.render.EpsilonFullbright;
import shit.zen.epsilon.modules.impl.render.EpsilonGameAnimation;
import shit.zen.epsilon.modules.impl.render.EpsilonHandView;
import shit.zen.epsilon.modules.impl.render.EpsilonHat;
import shit.zen.epsilon.modules.impl.render.EpsilonHealth;
import shit.zen.epsilon.modules.impl.render.EpsilonHitParticles;
import shit.zen.epsilon.modules.impl.render.EpsilonHoleESP;
import shit.zen.epsilon.modules.impl.render.EpsilonItemPhysics;
import shit.zen.epsilon.modules.impl.render.EpsilonJumpCircle;
import shit.zen.epsilon.modules.impl.render.EpsilonKillEffect;
import shit.zen.epsilon.modules.impl.render.EpsilonLogoutSpots;
import shit.zen.epsilon.modules.impl.render.EpsilonMasEffects;
import shit.zen.epsilon.modules.impl.render.EpsilonMotionBlur;
import shit.zen.epsilon.modules.impl.render.EpsilonNameTags;
import shit.zen.epsilon.modules.impl.render.EpsilonNoGhostBlocks;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;
import shit.zen.epsilon.modules.impl.render.EpsilonParticles;
import shit.zen.epsilon.modules.impl.render.EpsilonPopChams;
import shit.zen.epsilon.modules.impl.render.EpsilonServerGuard;
import shit.zen.epsilon.modules.impl.render.EpsilonShaders;
import shit.zen.epsilon.modules.impl.render.EpsilonSneakTweak;
import shit.zen.epsilon.modules.impl.render.EpsilonTNTTimer;
import shit.zen.epsilon.modules.impl.render.EpsilonTitleReplace;
import shit.zen.epsilon.modules.impl.render.EpsilonTotemAnimation;
import shit.zen.epsilon.modules.impl.render.EpsilonTrajectories;
import shit.zen.epsilon.modules.impl.render.EpsilonWorldTweaks;
import shit.zen.epsilon.modules.impl.render.EpsilonYsmModel;
import shit.zen.epsilon.modules.impl.render.EpsilonXray;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;

public class ModuleManager extends ClientBase {
    private final Map<String, Module> moduleMap = new ConcurrentHashMap<>();

    public ModuleManager() {
        ZenClient.getInstance().getEventBus().register(this);
    }

    public void initModules() {
        // Epsilon ported modules
        this.register(new EpsilonAimBot());
        this.register(new EpsilonAnchorBlast());
        this.register(new EpsilonAntiBot());
        this.register(new EpsilonAutoClicker());
        this.register(new EpsilonAutoDtap());
        this.register(new EpsilonAutoHitCrystal());
        this.register(new EpsilonAutoMend());
        this.register(new EpsilonAutoThrow());
        this.register(new EpsilonAutoTotem());
        this.register(new EpsilonAutoWeapon());
        this.register(new EpsilonBacktrack());
        this.register(new EpsilonCriticals());
        this.register(new EpsilonCrystalAura());
        this.register(new EpsilonCrystalBlocker());
        this.register(new EpsilonDoubleAnchor());
        this.register(new EpsilonElytraCombat());
        this.register(new EpsilonFakeLag());
        this.register(new EpsilonFeetTrap());
        this.register(new EpsilonHoverTotem());
        this.register(new EpsilonKeyPearl());
        this.register(new EpsilonKillAura());
        this.register(new EpsilonMaceAura());
        this.register(new EpsilonMultiAura());
        this.register(new EpsilonPacketMine());
        this.register(new EpsilonSafeAnchor());
        this.register(new EpsilonSafeCrystal());
        this.register(new EpsilonSilentAim());
        this.register(new EpsilonSpearKill());
        this.register(new EpsilonTriggerBot());
        this.register(new EpsilonZealotCrystalPlus());
        this.register(new EpsilonAutoArmor());
        this.register(new EpsilonAutoBan());
        this.register(new EpsilonAutoCrossbowRelease());
        this.register(new EpsilonAutoFirework());
        this.register(new EpsilonAutoKouZi());
        this.register(new EpsilonAutoMLG());
        this.register(new EpsilonAutoQueue());
        this.register(new EpsilonAutoTool());
        this.register(new EpsilonBedNuker());
        this.register(new EpsilonBreakCooldown());
        this.register(new EpsilonChestAura());
        this.register(new EpsilonDisabler());
        this.register(new EpsilonElytraSwap());
        this.register(new EpsilonFakePlayer());
        this.register(new EpsilonGhostHand());
        this.register(new EpsilonInputDisabler());
        this.register(new EpsilonInvManager());
        this.register(new EpsilonJumpCooldown());
        this.register(new EpsilonKeyFriend());
        this.register(new EpsilonMultiTask());
        this.register(new EpsilonNoFall());
        this.register(new EpsilonNoRotate());
        this.register(new EpsilonPacketEat());
        this.register(new EpsilonPlayerAlarms());
        this.register(new EpsilonSoundFX());
        this.register(new EpsilonStealer());
        this.register(new EpsilonTimer());
        this.register(new EpsilonUseCooldown());
        this.register(new EpsilonAutoBuild());
        this.register(new EpsilonAutoMap());
        this.register(new EpsilonAutoSprint());
        this.register(new EpsilonBlink());
        this.register(new EpsilonDolphin());
        this.register(new EpsilonEagle());
        this.register(new EpsilonElytraFly());
        this.register(new EpsilonElytraGrimAccelerate());
        this.register(new EpsilonFlight());
        this.register(new EpsilonGUIMove());
        this.register(new EpsilonGreatWall());
        this.register(new EpsilonHoleSnap());
        this.register(new EpsilonJumpReset());
        this.register(new EpsilonKeepSprint());
        this.register(new EpsilonMovementFix());
        this.register(new EpsilonNoSlowdown());
        this.register(new EpsilonPhase());
        this.register(new EpsilonReverseStep());
        this.register(new EpsilonScaffold());
        this.register(new EpsilonSafeWalk());
        this.register(new EpsilonSpeed());
        this.register(new EpsilonStep());
        this.register(new EpsilonStrafe());
        this.register(new EpsilonStuck());
        this.register(new EpsilonTargetStrafe());
        this.register(new EpsilonTelly());
        this.register(new EpsilonVelocity());
        this.register(new EpsilonAntiAlias());
        this.register(new EpsilonAspectRatio());
        this.register(new EpsilonBetterChat());
        this.register(new EpsilonBetterScoreboard());
        this.register(new EpsilonBlockESP());
        this.register(new EpsilonBlockHighlight());
        this.register(new EpsilonChams());
        this.register(new EpsilonCameraClip());
        this.register(new EpsilonCrystalChams());
        this.register(new EpsilonDerp());
        this.register(new EpsilonESP2D());
        this.register(new EpsilonFilter());
        this.register(new EpsilonCustomSky());
        this.register(new EpsilonFreeCamera());
        this.register(new EpsilonFullbright());
        this.register(new EpsilonGameAnimation());
        this.register(new EpsilonHandView());
        this.register(new EpsilonHat());
        this.register(new EpsilonHealth());
        this.register(new EpsilonHitParticles());
        this.register(new EpsilonHoleESP());
        this.register(new EpsilonJumpCircle());
        this.register(new EpsilonKillEffect());
        this.register(new EpsilonLogoutSpots());
        this.register(new EpsilonMasEffects());
        this.register(new EpsilonItemPhysics());
        this.register(new EpsilonMotionBlur());
        this.register(new EpsilonNameTags());
        this.register(new EpsilonNoGhostBlocks());
        this.register(new EpsilonNoRender());
        this.register(new EpsilonParticles());
        this.register(new EpsilonPopChams());
        this.register(new EpsilonServerGuard());
        this.register(new EpsilonShaders());
        this.register(new EpsilonSneakTweak());
        this.register(new EpsilonTNTTimer());
        this.register(new EpsilonTitleReplace());
        this.register(new EpsilonTotemAnimation());
        this.register(new EpsilonTrajectories());
        this.register(new EpsilonWorldTweaks());
        this.register(new EpsilonYsmModel());
        this.register(new EpsilonXray());
        this.register(new EpsilonClientSetting());
    }

    public void register(Module module) {
        this.moduleMap.put(module.getClass().getSimpleName(), module);
        module.registerSettings();
    }

    /**
     * Resolves a module by display name, falling back to a simple class name.
     *
     * <p>Config files store {@link Module#getName()}, which can contain spaces
     * (e.g. "Aim Bot"), while other callers pass the same name without spaces.
     * Both forms are accepted: an exact, case-insensitive display-name match is
     * tried first, then a match with spaces stripped from both the stored name
     * and the requested name. As a last resort the argument is treated as a
     * simple class name so callers can explicitly target a ported module.
     *
     * <p>Some modules share a display name after normalization. Resolution is
     * deterministic rather than dependent on hash-bucket iteration order:
     * candidates are sorted with epsilon-port packages first and then by fully
     * qualified class name, and a warning lists every candidate class.
     */
    public Module getModule(String string) {
        if (string == null) {
            throw new ModuleNotFoundException();
        }
        String normalized = StringUtils.replace(string, " ", "");
        List<Module> exactMatches = new ArrayList<>();
        List<Module> normalizedMatches = new ArrayList<>();
        for (Module candidate : this.moduleMap.values()) {
            String name = candidate.getName();
            if (name.equalsIgnoreCase(string)) {
                exactMatches.add(candidate);
            }
            if (StringUtils.replace(name, " ", "").equalsIgnoreCase(normalized)) {
                normalizedMatches.add(candidate);
            }
        }
        if (!exactMatches.isEmpty()) {
            return resolveAmbiguous(string, exactMatches);
        }
        if (!normalizedMatches.isEmpty()) {
            return resolveAmbiguous(string, normalizedMatches);
        }
        Module byClass = this.moduleMap.get(string);
        if (byClass != null) {
            return byClass;
        }
        throw new ModuleNotFoundException();
    }

    /** Explicit lookup by simple class name, e.g. "EpsilonKillAura" vs "KillAura". */
    public Module getModuleByClass(String simpleClassName) {
        if (simpleClassName != null) {
            Module module = this.moduleMap.get(simpleClassName);
            if (module == null) {
                for (Module candidate : this.moduleMap.values()) {
                    if (candidate.getClass().getSimpleName().equalsIgnoreCase(simpleClassName)) {
                        module = candidate;
                        break;
                    }
                }
            }
            if (module != null) {
                return module;
            }
        }
        throw new ModuleNotFoundException();
    }

    private static Module resolveAmbiguous(String requestedName, List<Module> matches) {
        if (matches.size() == 1) {
            return matches.get(0);
        }
        List<Module> sorted = new ArrayList<>(matches);
        sorted.sort(ModuleManager::compareResolutionPriority);
        String candidates = sorted.stream()
                .map(module -> module.getClass().getName())
                .collect(Collectors.joining(", "));
        Module selected = sorted.get(0);
        logger.warn("Ambiguous module name '{}': candidates [{}]; deterministically selecting {} "
                + "(epsilon-port modules first, then fully qualified class name).",
                requestedName, candidates, selected.getClass().getName());
        return selected;
    }

    private static int compareResolutionPriority(Module a, Module b) {
        boolean aEpsilon = a.getClass().getPackageName().contains("epsilon");
        boolean bEpsilon = b.getClass().getPackageName().contains("epsilon");
        if (aEpsilon != bEpsilon) {
            return aEpsilon ? -1 : 1;
        }
        return a.getClass().getName().compareTo(b.getClass().getName());
    }

    public <T extends Module> T getModule(Class<T> clazz) {
        Module module = clazz.cast(this.moduleMap.get(clazz.getSimpleName()));
        if (module == null) {
            throw new ModuleNotFoundException();
        }
        return (T) module;
    }

    public List<Module> getModules() {
        return this.moduleMap.values().stream().toList();
    }

    public List<Module> getModulesByCategory(Category category) {
        return this.moduleMap.values().stream()
                .filter(module -> module.getCategory().equals(category))
                .sorted((a, b) -> a.getName().compareTo(b.getName()))
                .collect(Collectors.toList());
    }

    @EventTarget
    public void onKey(KeyEvent event) {
        if (mc.screen == null) {
            EpsilonClientSetting cs = EpsilonClientSetting.INSTANCE;
            if (event.isPressed() && cs != null && event.getKeyCode() == cs.getGuiKey()) {
                shit.zen.epsilon.gui.EpsilonGuiIntegration.openClickGui();
                return;
            }
            for (Module module : this.moduleMap.values()) {
                if (module.getKey() != 0 && module.getKey() == event.getKeyCode() && event.isPressed()) {
                    module.toggle();
                    shit.zen.epsilon.manager.EpsilonNotificationManager.moduleToggled(module);
                }
            }
        }
    }

}
