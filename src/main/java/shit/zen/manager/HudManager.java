package shit.zen.manager;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.gui.IntroAnimation;
import shit.zen.hud.HudElement;
import shit.zen.event.EventTarget;
import shit.zen.epsilon.hud.EpsilonHotkey;
import shit.zen.epsilon.hud.EpsilonInventory;
import shit.zen.epsilon.hud.EpsilonIsland;
import shit.zen.epsilon.hud.EpsilonModuleList;
import shit.zen.epsilon.hud.EpsilonMTF;
import shit.zen.epsilon.hud.EpsilonNotifications;
import shit.zen.epsilon.hud.EpsilonPlayerInfo;
import shit.zen.epsilon.hud.EpsilonScaffoldBlock;
import shit.zen.epsilon.hud.EpsilonTargetHUD;
import shit.zen.epsilon.hud.EpsilonVictoryBanner;
import shit.zen.epsilon.hud.EpsilonWatermark;

public class HudManager {
    private final Map<String, HudElement> hudElements = new HashMap<>();

    public HudManager() {
        this.init();
    }

    public void init() {
        this.registerHudElement(new EpsilonHotkey());
        this.registerHudElement(new EpsilonInventory());
        this.registerHudElement(new EpsilonIsland());
        this.registerHudElement(new EpsilonModuleList());
        this.registerHudElement(new EpsilonMTF());
        this.registerHudElement(new EpsilonNotifications());
        this.registerHudElement(new EpsilonPlayerInfo());
        this.registerHudElement(new EpsilonScaffoldBlock());
        this.registerHudElement(new EpsilonTargetHUD());
        this.registerHudElement(new EpsilonVictoryBanner());
        this.registerHudElement(new EpsilonWatermark());
    }

    private void registerHudElement(HudElement hudElement) {
        ZenClient.getInstance().getModuleManager().register(hudElement);
        this.hudElements.put(hudElement.getClass().getSimpleName(), hudElement);
    }

    public <T extends HudElement> T getHudElement(Class<T> clazz) {
        return clazz.cast(this.hudElements.get(clazz.getSimpleName()));
    }

    public HudElement getHudElementByName(String string) {
        return this.hudElements.values().stream().filter(hudElement -> hudElement.getName().equalsIgnoreCase(string)).findFirst().orElse(null);
    }

    public Collection<HudElement> getHudElements() {
        return this.hudElements.values();
    }

    @EventTarget
    public void onTick(TickEvent tickEvent) {
        if (ClientBase.mc.screen == null) {
            try {
                for (HudElement hudElement : ZenClient.getInstance().getHudManager().getHudElements()) {
                    hudElement.stopDragging();
                }
            } catch (Exception exception) {
                ClientBase.logger.error(exception);
                ClientBase.logger.error(exception.getMessage());
            }
        }
    }

    @EventTarget
    public void onRender2D(Render2DEvent render2DEvent) {
        if (IntroAnimation.isRunning()) {
            return;
        }
        for (HudElement hudElement : this.getHudElements()) {
            if (!hudElement.isEnabled()) continue;
            hudElement.onRender2D(render2DEvent, hudElement.getRenderX(), hudElement.getRenderY());
        }
    }

    @EventTarget
    public void onGlRender(GlRenderEvent glRenderEvent) {
        if (IntroAnimation.isRunning()) {
            return;
        }
        for (HudElement hudElement : this.getHudElements()) {
            if (!hudElement.isEnabled()) continue;
            hudElement.onGlRender(glRenderEvent, hudElement.getRenderX(), hudElement.getRenderY());
        }
    }
}