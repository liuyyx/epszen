package shit.zen.epsilon.ysm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * YSM 模型的原始（未烘焙）数据 POJO，移植自
 * {@code com.github.epsilon.ysm.resource.pojo.RawYsmModel}。
 *
 * <p>字段名保持共享契约：{@link RawKeyframe#hasPre} 对应源 POJO 的
 * {@code hasPreData}；其余嵌套类型与源 POJO 同名，便于 Gson 直接填充，
 * 也便于动画/渲染侧按契约引用 {@code RawYsmModel.RawAnimation} 等类型。</p>
 *
 * <p>这里只描述数据；目录/二进制解析在 {@link YsmModelParser}，网格数据在
 * {@link YsmModelData}。</p>
 */
public class RawYsmModel {
    public String modelId;
    public int formatVersion;
    public RawMetadata metadata = new RawMetadata();
    public RawProperties properties = new RawProperties();
    public RawMainEntity mainEntity = new RawMainEntity();
    public Map<String, RawSubEntity> vehicles = new LinkedHashMap<>();
    public Map<String, RawSubEntity> projectiles = new LinkedHashMap<>();
    public Map<String, RawDataFile> soundFiles = new LinkedHashMap<>();
    public Map<String, RawDataFile> functionFiles = new LinkedHashMap<>();
    /** locale -&gt; key/value */
    public Map<String, RawLanguageFile> languageFiles = new LinkedHashMap<>();
    public RawFooter footer = new RawFooter();

    /** 玩家（main）实体。armModel 与 mainModel 是两棵不同的骨骼树。 */
    public static class RawMainEntity {
        public RawGeometry mainModel;
        public RawGeometry armModel;
        public Map<String, RawTexture> textures = new LinkedHashMap<>();
        /** key 为 main/arm/extra/...，见 {@link YsmModelParser#animKeyFromType(int)} */
        public Map<String, RawAnimationFile> animationFiles = new LinkedHashMap<>();
        public Map<String, RawAnimationController> animationControllers = new LinkedHashMap<>();
    }

    /** 载具/抛射物等子实体；仅在二进制格式里携带自己的模型与纹理。 */
    public static class RawSubEntity {
        public String identifier;
        public String[] matchIds;
        public RawGeometry model;
        public Map<String, RawTexture> textures = new LinkedHashMap<>();
        public Map<String, RawAnimationFile> animationFiles = new LinkedHashMap<>();
        public Map<String, RawAnimationController> animationControllers = new LinkedHashMap<>();
    }

    /**
     * 烘焙后的几何数据。pivot/rotation 保留源文件数值（pivot 为像素，rotation
     * 为弧度）；face.positions 已换算为方块单位。
     */
    public static class RawGeometry {
        /** 1=main, 2=arm, 3=arrow */
        public int modelType;
        public String identifier = "";
        public String sha256 = "";
        public float textureWidth = 64f;
        public float textureHeight = 64f;
        public float visibleBoundsWidth;
        public float visibleBoundsHeight;
        public float[] visibleBoundsOffset;
        public float unkFloat1, unkFloat2;

        // 源文件中读取但未使用、通常为 0 的尾部字段。
        public int footerPad1, footerPad2, footerPad3;

        public List<RawBone> bones = new ArrayList<>();
    }

    public static class RawBone {
        public String name;
        public String parentName;
        public float[] pivot = new float[3];
        public float[] rotation = new float[3];
        // 二进制文件中的未知 padding，通常为 0；保留以便二进制往返。
        public int unkPad1, unkPad2, unkPad3, unkPad4, unkPad5;
        public List<RawCube> cubes = new ArrayList<>();
    }

    public static class RawCube {
        public List<RawFace> faces = new ArrayList<>();
        // 作用不明且通常为 0。
        public int unkInt1, unkInt2, unkInt3;
    }

    public static class RawFace {
        public float[] normal = new float[3];
        /** 4 个顶点的 xyz（方块单位）。 */
        public float[][] positions = new float[4][3];
        public float[] u = new float[4];
        public float[] v = new float[4];
    }

    public static class RawAnimationFile {
        // 1 main, 2 arm, 3 extra, 4 tac, 5 arrow, 6 carryon, 7 parcool,
        // 8 swem, 9 slashblade, 10 tlm, 11 fp_arm, 12 immersive_melodies,
        // 13 irons_spell_books
        public int animType;
        public String fileHash;
        public Map<String, RawAnimation> animations = new LinkedHashMap<>();
    }

    public static class RawAnimation {
        public String name;
        /** 秒；二进制里以 tick 存储，读取时 /20。 */
        public float length;
        /** 0=once, 1=loop, 2=未指定（JSON 缺省）, 3=hold_on_last_frame */
        public int loopMode;
        /** Float 或 String（Molang 表达式）。 */
        public Object blendWeight;

        // 作用不明且通常为 0。
        public int unkInt1, unkInt2, unkInt4;

        public List<RawBoneAnimation> boneAnimations = new ArrayList<>();
        public List<RawTimelineEvent> timelineEvents = new ArrayList<>();
        public List<RawSoundEffect> soundEffects = new ArrayList<>();
    }

    public static class RawBoneAnimation {
        public String boneName;
        public List<RawKeyframe> rotation = new ArrayList<>();
        public List<RawKeyframe> position = new ArrayList<>();
        public List<RawKeyframe> scale = new ArrayList<>();
    }

    public static class RawKeyframe {
        public float timestamp;
        /** 0=linear, 1=step, 2=catmullrom */
        public int interpolationMode;
        /** 长度 3；元素为 Float 或 Molang String。 */
        public Object[] postData = new Object[3];
        public Object[] preData = new Object[3];
        /** 契约字段名（源 POJO 中叫 hasPreData）。 */
        public boolean hasPre;
    }

    public static class RawTimelineEvent {
        public float timestamp;
        public List<String> events = new ArrayList<>();
    }

    public static class RawSoundEffect {
        public String effectName;
        public float timestamp;
    }

    public static class RawTexture {
        public String name;
        public String hash;
        public int width;
        public int height;
        /** 2=PNG, -1=裸 RGBA, 0/1=可由 ImageIO 解码, 3=JPEG, 4=WEBP, 5=AVIF */
        public int imageFormat;
        public byte[] data;

        /** 缺省为 1；旧格式（≤15）常为 0，现代格式（≥26）几乎全为 1。 */
        public int unknownFlag;
        /** 法线/高光贴图；网格导出只使用主纹理，见 YsmModelData。 */
        public List<SubTexture> subTextures = new ArrayList<>();

        public static class SubTexture {
            public String hash;
            /** 1=法线贴图, 2=高光贴图 */
            public int specularType;
            public int width;
            public int height;
            public int imageFormat;
            public byte[] data;
            public int unknownFlag;
        }
    }

    public static class RawAnimationController {
        public String name;
        public String hash;
        public String animationName;
        public String initialState;
        /** 通常为 0，历史遗留字段。 */
        public int legacyUnknownInt;
        public List<RawControllerState> states = new ArrayList<>();
    }

    public static class RawControllerState {
        public String name;
        /** 动画名 -&gt; Molang 条件 */
        public Map<String, String> animations = new LinkedHashMap<>();
        /** 目标状态名 -&gt; Molang 条件 */
        public Map<String, String> transitions = new LinkedHashMap<>();
        public List<String> onEntry = new ArrayList<>();
        public List<String> onExit = new ArrayList<>();
        public List<String> soundEffects = new ArrayList<>();
        public float blendTransitionValue;
        public boolean blendViaShortestPath;
        public Map<Float, Float> blendTransitions = new LinkedHashMap<>();
    }

    public static class RawMetadata {
        public String name = "";
        public String tips = "";
        public String licenseType = "";
        public String licenseDescription = "";
        public List<Author> authors = new ArrayList<>();
        public Map<String, String> links = new LinkedHashMap<>();
        public List<RawImage> extraAvatars = new ArrayList<>();

        public static class Author {
            public String name = "";
            public String role = "";
            public String comment = "";
            public Map<String, String> contacts = new LinkedHashMap<>();
            public String avatar = "";
            public RawImage avatarImage = null;
        }
    }

    public static class RawImage {
        public String name;
        public byte[] data;
        public int width;
        public int height;
        public int format;
        /** 通常为 1。 */
        public int unknownFlag;
        public boolean isPng;
    }

    public static class RawProperties {
        public String sha256 = "";
        public float widthScale = 0.7f;
        public float heightScale = 0.7f;
        public String defaultTexture = "default";
        public String previewAnimation = "";

        public boolean isFree;
        public boolean renderLayersFirst;
        public boolean allCutout;
        public boolean disablePreviewRotation;
        public boolean guiNoLighting;
        public boolean mergeMultilineExpr = true;

        public String guiForeground = "";
        public String guiBackground = "";

        public List<RawImage> backgroundImages = new ArrayList<>();

        public Map<String, String> extraAnimations = new LinkedHashMap<>();
        public List<ExtraAnimationClassify> extraAnimationClassifies = new ArrayList<>();
        public List<ExtraAnimationButton> extraAnimationButtons = new ArrayList<>();
    }

    public static class ExtraAnimationClassify {
        public String id;
        public Map<String, String> extras = new LinkedHashMap<>();
    }

    public static class ExtraAnimationButton {
        public String id;
        public String name;
        public String description;
        public List<ConfigForm> forms = new ArrayList<>();
    }

    public static class ConfigForm {
        /** checkbox, radio, range */
        public String type;
        public String title;
        public String description;
        public String defaultValue;
        public float step, min, max;
        public Map<String, String> labels = new LinkedHashMap<>();
    }

    public static class RawDataFile {
        public String hash = "";
        public byte[] data;

        public RawDataFile() {
        }

        public RawDataFile(String hash, byte[] data) {
            this.hash = hash;
            this.data = data;
        }
    }

    public static class RawLanguageFile {
        public String hash = "";
        public Map<String, String> data = new LinkedHashMap<>();

        public RawLanguageFile() {
        }

        public RawLanguageFile(String hash, Map<String, String> data) {
            this.hash = hash;
            this.data = data;
        }
    }

    public static class RawFooter {
        public int version = 65535;
        /** 通常为 1。 */
        public int unkInt1 = 1;
        public String rand = "";
        public long time;
        public String extra = "";
        /** format >= 24，通常为 0。 */
        public int unkInt2;
    }
}
