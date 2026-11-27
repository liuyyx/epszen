package shit.zen.config;

import java.awt.Color;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import shit.zen.ZenClient;
import shit.zen.config.Config;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.EpsilonColorSetting;
import shit.zen.hud.HudElement;
import shit.zen.modules.Module;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.RegistryListSetting;

public class ValuesConfig
extends Config {
    private static final Logger LOGGER = LogManager.getLogger(ValuesConfig.class);

    public ValuesConfig() {
        super("values.cfg");
    }

    @Override
    public void read(BufferedReader bufferedReader) throws IOException {
        String string;
        while ((string = bufferedReader.readLine()) != null) {
            try {
                String[] stringArray = string.split(":", 4);
                if (stringArray.length != 4) {
                    LOGGER.error("Failed to read line {}!", string);
                    continue;
                }
                String string2 = stringArray[0];
                String string3 = stringArray[1];
                String string4 = stringArray[2];
                String string5 = stringArray[3];
                Module module = ZenClient.getInstance().getModuleManager().getModule(string3);
                if (module == null) continue;
                String string6 = string;
                if (module instanceof HudElement hudElement) {
                    try {
                        if (string2.equals("P")) {
                            if (string4.equals("X")) {
                                hudElement.setX(Float.parseFloat(string5));
                            }
                            if (string4.equals("Y")) {
                                hudElement.setY(Float.parseFloat(string5));
                            }
                        }
                    } catch (Exception exception) {
                        LOGGER.error("Failed to set position of {}!", hudElement.getName());
                    }
                }
                module.getSettings().forEach(setting -> {
                    if (!string4.equals(setting.getName())) {
                        return;
                    }
                    switch (string2) {
                        case "B":
                            if (setting instanceof BooleanSetting booleanSetting) {
                                booleanSetting.setValue(Boolean.parseBoolean(string5));
                            } else {
                                logValueTypeError(string2, setting, string5, string6);
                                return;
                            }
                            break;
                        case "F":
                            if (setting instanceof NumberSetting numberSetting) {
                                numberSetting.setValue(Float.parseFloat(string5));
                            } else if (setting instanceof ColorSetting colorSetting) {
                                colorSetting.setValue(new Color(Integer.parseInt(string5), true));
                            } else if (setting instanceof EpsilonColorSetting epsilonColorSetting) {
                                epsilonColorSetting.setValue(new Color(Integer.parseInt(string5), true));
                            } else {
                                logValueTypeError(string2, setting, string5, string6);
                                return;
                            }
                            break;
                        case "MV":
                            if (setting instanceof MultiSelectSetting multiSelectSetting) {
                                if (string5.isEmpty()) {
                                    multiSelectSetting.setValue(new ArrayList<>());
                                } else {
                                    multiSelectSetting.setValue(new ArrayList<>(Arrays.asList(string5.split(","))));
                                }
                            } else {
                                logValueTypeError(string2, setting, string5, string6);
                                return;
                            }
                            break;
                        case "RL":
                            if (setting instanceof RegistryListSetting<?> registrySetting) {
                                if (string5.isEmpty()) {
                                    registrySetting.setIds(List.of());
                                } else {
                                    registrySetting.setIds(Arrays.asList(string5.split(",")));
                                }
                            } else {
                                logValueTypeError(string2, setting, string5, string6);
                                return;
                            }
                            break;
                        case "M":
                            if (setting instanceof ModeSetting modeSetting) {
                                if (!string5.isEmpty()) {
                                    modeSetting.setValue(string5);
                                }
                            } else {
                                logValueTypeError(string2, setting, string5, string6);
                                return;
                            }
                            break;
                        case "C":
                            if (setting instanceof ColorSetting colorSetting) {
                                colorSetting.setValue(new Color(Integer.parseInt(string5), true));
                            } else if (setting instanceof EpsilonColorSetting epsilonColorSetting) {
                                epsilonColorSetting.setValue(new Color(Integer.parseInt(string5), true));
                            } else if (setting instanceof NumberSetting numberSetting) {
                                numberSetting.setValue(Integer.parseInt(string5));
                            } else {
                                logValueTypeError(string2, setting, string5, string6);
                                return;
                            }
                            break;
                        case "S":
                            if (setting.getValue() instanceof String) {
                                setSettingValue(setting, string5);
                            } else {
                                logValueTypeError(string2, setting, string5, string6);
                                return;
                            }
                            break;
                        case "K":
                            if (setting.getValue() instanceof Integer) {
                                setSettingValue(setting, Integer.parseInt(string5));
                            } else {
                                logValueTypeError(string2, setting, string5, string6);
                                return;
                            }
                            break;
                        case "SL":
                            if (setting.getValue() instanceof List<?>) {
                                List<String> stringValues = string5.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(string5.split(",")));
                                setSettingValue(setting, stringValues);
                            } else {
                                logValueTypeError(string2, setting, string5, string6);
                                return;
                            }
                            break;
                        default:
                            LOGGER.error("Unknown value type of {}!", string3);
                    }
                });
            } catch (Exception exception) {
                LOGGER.error("Failed to read value {}!: {}", string, exception);
            }
        }
    }

    @Override
    public void save(BufferedWriter bufferedWriter) throws IOException {
        for (Module module : ZenClient.getInstance().getModuleManager().getModules()) {
            if (module instanceof HudElement hudElement) {
                bufferedWriter.write(String.format((String)"P:%s:X:%s\n", (Object[])new Object[]{module.getName(), hudElement.getX()}));
                bufferedWriter.write(String.format((String)"P:%s:Y:%s\n", (Object[])new Object[]{module.getName(), hudElement.getY()}));
            }
            module.getSettings().forEach(setting -> {
                try {
                    if (setting instanceof BooleanSetting booleanSetting) {
                        bufferedWriter.write(String.format((String)"B:%s:%s:%s\n", (Object[])new Object[]{module.getName(), booleanSetting.getName(), booleanSetting.getValue()}));
                    } else if (setting instanceof NumberSetting numberSetting) {
                        bufferedWriter.write(String.format((String)"F:%s:%s:%s\n", (Object[])new Object[]{module.getName(), numberSetting.getName(), numberSetting.getValue()}));
                    } else if (setting instanceof ModeSetting modeSetting) {
                        bufferedWriter.write(String.format((String)"M:%s:%s:%s\n", (Object[])new Object[]{module.getName(), modeSetting.getName(), modeSetting.getValue()}));
                    } else if (setting instanceof RegistryListSetting<?> registrySetting) {
                        bufferedWriter.write(String.format((String)"RL:%s:%s:%s\n", (Object[])new Object[]{module.getName(), registrySetting.getName(), String.join(",", registrySetting.getIds())}));
                    } else if (setting instanceof ColorSetting colorSetting) {
                        bufferedWriter.write(String.format((String)"C:%s:%s:%s\n", (Object[])new Object[]{module.getName(), colorSetting.getName(), colorSetting.getValue().getRGB()}));
                    } else if (setting instanceof EpsilonColorSetting epsilonColorSetting) {
                        bufferedWriter.write(String.format((String)"C:%s:%s:%s\n", (Object[])new Object[]{module.getName(), epsilonColorSetting.getName(), epsilonColorSetting.getValue().getRGB()}));
                    } else if (setting.getValue() instanceof Integer keybindValue) {
                        bufferedWriter.write(String.format((String)"K:%s:%s:%s\n", (Object[])new Object[]{module.getName(), setting.getName(), keybindValue}));
                    } else if (setting.getValue() instanceof String stringValue) {
                        bufferedWriter.write(String.format((String)"S:%s:%s:%s\n", (Object[])new Object[]{module.getName(), setting.getName(), stringValue}));
                    } else if (isStringList(setting.getValue())) {
                        List<?> stringValues = (List<?>) setting.getValue();
                        bufferedWriter.write(String.format((String)"SL:%s:%s:%s\n", (Object[])new Object[]{module.getName(), setting.getName(), String.join(",", stringValues.stream().map(Object::toString).toList())}));
                    } else {
                        // ButtonSetting (Setting<Runnable>) has no simple text representation and is intentionally not persisted.
                        LOGGER.debug("Skipping non-persistable value of {} ({})", setting.getName(), setting.getValue());
                    }
                } catch (Exception exception) {
                    LOGGER.error("Failed to save value {}!", setting.getName());
                }
            });
        }
    }

    private static boolean isStringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return false;
        }
        for (Object element : list) {
            if (!(element instanceof String)) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static void setSettingValue(Setting<?> setting, Object value) {
        ((Setting<Object>) setting).setValue(value);
    }

    private static void logValueTypeError(String type, Setting<?> setting, String value, String line) {
        LOGGER.error("Incompatible {} value for setting {} ({}): {}", type, setting.getName(), value, line);
    }

}