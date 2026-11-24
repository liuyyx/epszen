package shit.zen.epsilon.modules.impl.render;

import java.awt.Color;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.StringSetting;
import shit.zen.utils.render.ColorUtil;

/**
 * Port of Epsilon's Title Replace module to MC 1.20.1 / OpenZen.
 *
 * <p>OpenZen's ReceivePacketEvent is read-only and its PacketEvent.setPacket is not
 * propagated by ConnectionPatch, so a matching packet is cancelled and the rebuilt
 * packet is handed directly to the client packet listener on the same (client) thread
 * that fired ReceivePacketEvent.</p>
 */
public class EpsilonTitleReplace extends Module {

    public static EpsilonTitleReplace INSTANCE;

    private final StringSetting value = new StringSetting("Value", "跨圈皇帝萌萌刻");

    private final BooleanSetting gradient = new BooleanSetting("Gradient", true);
    private final ColorSetting color = new ColorSetting("Color", new Color(0x55FFFF), () -> !gradient.getValue());
    private final ColorSetting startColor = new ColorSetting("Start Color", new Color(255, 183, 197), gradient::getValue);
    private final ColorSetting endColor = new ColorSetting("End Color", new Color(255, 133, 161), gradient::getValue);

    private static final Pattern PATTERN = Pattern.compile("(祝你好运\\s*)[^!！\\n]*");

    public EpsilonTitleReplace() {
        super("Title Replace", Category.PLAYER);
        INSTANCE = this;
    }

    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        if (mc == null || mc.player == null || mc.getConnection() == null) {
            return;
        }

        Packet<ClientGamePacketListener> packet = event.getPacket();
        Component original;
        if (packet instanceof ClientboundSetTitleTextPacket title) {
            original = title.getText();
        } else if (packet instanceof ClientboundSetSubtitleTextPacket subtitle) {
            original = subtitle.getText();
        } else if (packet instanceof ClientboundSetActionBarTextPacket actionBar) {
            original = actionBar.getText();
        } else {
            return;
        }

        Component replaced = replace(original);
        if (replaced == null) {
            return;
        }

        Packet<ClientGamePacketListener> modified;
        if (packet instanceof ClientboundSetTitleTextPacket) {
            modified = new ClientboundSetTitleTextPacket(replaced);
        } else if (packet instanceof ClientboundSetSubtitleTextPacket) {
            modified = new ClientboundSetSubtitleTextPacket(replaced);
        } else {
            modified = new ClientboundSetActionBarTextPacket(replaced);
        }

        event.setCancelled(true);
        modified.handle(mc.getConnection());
    }

    private Component replace(Component component) {
        String flat = component.getString();
        Matcher matcher = PATTERN.matcher(flat);
        if (!matcher.find()) {
            return null;
        }
        String prefix = flat.substring(0, matcher.start()) + matcher.group(1);
        String tail = flat.substring(matcher.end());
        return Component.literal(prefix).append(styledValue()).append(Component.literal(tail));
    }

    private Component styledValue() {
        String text = value.getValue();
        if (!gradient.getValue()) {
            return colored(text, color.getValue().getRGB());
        }

        int[] codePoints = text.codePoints().toArray();
        MutableComponent result = Component.empty();
        for (int i = 0; i < codePoints.length; i++) {
            float progress = codePoints.length == 1 ? 0.0f : (float) i / (codePoints.length - 1);
            int interpolated = ColorUtil.interpolateColor(
                    startColor.getValue().getRGB(), endColor.getValue().getRGB(), progress);
            result.append(colored(Character.toString(codePoints[i]), interpolated));
        }
        return result;
    }

    private static Component colored(String text, int argb) {
        return Component.literal(text).setStyle(Style.EMPTY.withColor(argb & 0xFFFFFF));
    }
}
