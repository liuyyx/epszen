package shit.zen.epsilon.ysm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * YSM 资源解析：文件夹 / .zip（zipfs）里的 ysm.json + 引用文件，以及未压缩的
 * 现代二进制 .ysm。移植自源 YSMFolderDeserializer、YSMBinaryDeserializer、
 * YSMByteBuf 的关键逻辑；输出统一为 {@link RawYsmModel}，再由
 * {@link #buildModel(RawYsmModel)} / {@link #buildArmModel(RawYsmModel)} 烘焙网格。
 *
 * <p><b>明确未支持的格式（不提供假实现）：</b></p>
 * <ul>
 *   <li>格式 version &lt; 16 的旧二进制布局（V1/V15：不同的模型/纹理/动画表、
 *       旧控制器和加密标志），只解析现代布局；旧版 JSON 文件夹仍支持。</li>
 *   <li>加密的 .ysm（BOM + {@code YSGP} 头）以及 zstd 压缩帧（{@code 28 B5 2F FD}）：
 *       需要源项目的 CityHash/XChaCha20/MT19937/zstd 解码链，遇到即抛
 *       {@link UnsupportedOperationException}。</li>
 *   <li>WebP/AVIF 纹理：不移植解码器，{@link YsmModelData} 会跳过这些纹理；
 *       subTexture（法线/高光）会填进 POJO 但不导出到网格纹理表。</li>
 *   <li>二进制 footer/{@code unk*} 字段、GUI 背景/头像图片、声音/语言/函数文件
 *       会填入 POJO（主模块可按需要使用），但不参与网格烘焙。</li>
 *   <li>几何 JSON 只取 {@code minecraft:geometry} 的第一个条目；Molang 表达式
 *       原样作为 String 保存在关键帧数据中，求值在 YsmExpression/动画播放器。</li>
 * </ul>
 */
public final class YsmModelParser {
    private static final long MAX_FILE_BYTES = 256L * 1024L * 1024L;
    private static final int MAX_ARRAY_BYTES = 256 * 1024 * 1024;
    private static final int MAX_STRING_BYTES = 16 * 1024 * 1024;
    private static final byte[] EMPTY = new byte[0];

    private YsmModelParser() {
    }

    // ==================== 公开入口 ====================

    /** 解析文件夹、zip/.ysm 容器（zipfs），或未压缩的现代二进制 .ysm。 */
    public static RawYsmModel parse(Path source) throws IOException {
        if (source == null) {
            throw new IOException("Model source is null");
        }
        if (!Files.exists(source)) {
            throw new IOException("Model source not found: " + source);
        }
        if (Files.isDirectory(source)) {
            return parseFolder(source);
        }
        String name = source.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".zip")) {
            return parseZip(source);
        }
        if (name.endsWith(".ysm")) {
            // 很多 .ysm 实际是 zip 容器（里面是 ysm.json + 资源）；先按 zipfs 尝试，
            // 失败再按未压缩二进制解析。
            try {
                return parseZip(source);
            } catch (IOException | RuntimeException notAZip) {
                return parseYsmFile(source);
            }
        }
        throw new IOException("Unsupported model source (expected directory, .zip or .ysm): " + source);
    }

    /** 主模型网格（骨骼 + 四边形 + PNG 纹理）。 */
    public static YsmModelData buildModel(RawYsmModel raw) {
        return YsmModelData.buildModel(raw);
    }

    /** 第一人称手模网格；armModel 有独立的骨骼树。 */
    public static YsmModelData buildArmModel(RawYsmModel raw) {
        return YsmModelData.buildArmModel(raw);
    }

    /** 仅烘焙一段几何（例如直接给出 raw.mainEntity.armModel），不复制纹理。 */
    public static YsmModelData buildArmModel(RawYsmModel.RawGeometry rawGeometry) {
        return YsmModelData.buildGeometry(rawGeometry);
    }

    private static RawYsmModel parseZip(Path source) throws IOException {
        URI uri = URI.create("jar:" + source.toUri());
        FileSystem fs = null;
        boolean created = false;
        try {
            try {
                fs = FileSystems.newFileSystem(uri, Map.of());
                created = true;
            } catch (FileSystemAlreadyExistsException reused) {
                fs = FileSystems.getFileSystem(uri);
            }
            return parseFolder(fs.getPath("/"));
        } catch (RuntimeException e) {
            throw new IOException("Failed to read model archive: " + source, e);
        } finally {
            if (created && fs != null) {
                fs.close();
            }
        }
    }

    /**
     * 未压缩的现代 .ysm：可选 2 字节 garbage 头（YSMByteBuf.skipGarbageHeader：
     * byte0 的高位为 1、byte1 为 0，跳过 2 + (byte0 &amp; 0x7F) 字节），随后是 4 字节
     * 小端 format。加密头与 zstd 帧直接拒绝，旧版（&lt;16）布局不在范围内。
     */
    private static RawYsmModel parseYsmFile(Path source) throws IOException {
        byte[] data = readAll(source);
        int offset = 0;
        if (data.length >= 2 && (data[0] & 0x80) != 0 && data[1] == 0) {
            offset = 2 + (data[0] & 0x7F);
            if (offset + 4 > data.length) {
                throw new IOException("Truncated .ysm garbage header: " + source);
            }
        }
        if (data.length < offset + 4) {
            throw new IOException("Truncated .ysm file: " + source);
        }
        if (data.length >= offset + 7 && (data[offset] & 0xFF) == 0xEF && (data[offset + 1] & 0xFF) == 0xBB
                && (data[offset + 2] & 0xFF) == 0xBF && data[offset + 3] == 'Y'
                && data[offset + 4] == 'S' && data[offset + 5] == 'G' && data[offset + 6] == 'P') {
            throw new UnsupportedOperationException(
                    "Encrypted .ysm (YSGP) requires the YSM crypto/zstd chain and is not supported by this parser");
        }
        if ((data[offset] & 0xFF) == 0x28 && (data[offset + 1] & 0xFF) == 0xB5
                && (data[offset + 2] & 0xFF) == 0x2F && (data[offset + 3] & 0xFF) == 0xFD) {
            throw new UnsupportedOperationException("zstd-compressed .ysm is not supported by this parser");
        }
        int format = littleEndianInt(data, offset);
        if (format < 16) {
            throw new UnsupportedOperationException(
                    "Legacy binary YSM format " + format + " (<16) is not supported; use a folder model");
        }
        if (format > 128) {
            throw new IOException("Implausible YSM format version: " + format);
        }
        return parseBinary(data, format, offset);
    }

    private static byte[] readAll(Path path) throws IOException {
        long size = Files.size(path);
        if (size < 0 || size > MAX_FILE_BYTES) {
            throw new IOException("Model file too large: " + path);
        }
        return Files.readAllBytes(path);
    }

    private static int littleEndianInt(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    // ==================== 文件夹 / JSON ====================

    private static RawYsmModel parseFolder(Path root) throws IOException {
        Map<String, String> md5Map = new TreeMap<>();
        byte[] jsonBytes = readResource(root, "ysm.json", md5Map);
        if (jsonBytes == null) {
            throw new IOException("Missing ysm.json in the provided model folder");
        }
        JsonObject rootJson = asObject(JsonParser.parseString(new String(jsonBytes, StandardCharsets.UTF_8)));
        if (rootJson == null) {
            throw new IOException("ysm.json is not a JSON object");
        }

        RawYsmModel model = new RawYsmModel();
        model.formatVersion = 65535;
        if (rootJson.has("metadata") && rootJson.get("metadata").isJsonObject()) {
            parseMetadataJson(model, rootJson.getAsJsonObject("metadata"), root, md5Map);
        }
        if (rootJson.has("properties") && rootJson.get("properties").isJsonObject()) {
            parsePropertiesJson(model, rootJson.getAsJsonObject("properties"), root, md5Map);
        }
        if (rootJson.has("files") && rootJson.get("files").isJsonObject()) {
            JsonObject files = rootJson.getAsJsonObject("files");
            if (files.has("player") && files.get("player").isJsonObject()) {
                parsePlayerJson(model, files.getAsJsonObject("player"), root, md5Map);
            }
            if (files.has("vehicles")) {
                parseSubEntitiesJson(files.get("vehicles"), model.vehicles, "vehicle", root, md5Map);
            }
            if (files.has("projectiles")) {
                parseSubEntitiesJson(files.get("projectiles"), model.projectiles, "projectile", root, md5Map);
            }
        }
        parseGlobalResources(root, model, md5Map);

        model.properties.sha256 = folderHash(md5Map);
        model.footer.version = 65535;
        return model;
    }

    /** 读取引用文件；拒绝越出模型根目录的路径，并限制单文件大小。 */
    private static byte[] readResource(Path root, String relative, Map<String, String> md5Map) {
        if (relative == null || relative.isEmpty()) {
            return null;
        }
        String normalized = relative.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        try {
            Path target = root.resolve(normalized).normalize();
            if (!target.startsWith(root) || !Files.isRegularFile(target)) {
                return null;
            }
            if (Files.size(target) > MAX_FILE_BYTES) {
                return null;
            }
            byte[] data = Files.readAllBytes(target);
            md5Map.putIfAbsent(normalized, md5Hex(data));
            return data;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void parseMetadataJson(RawYsmModel model, JsonObject obj, Path root, Map<String, String> md5Map) {
        model.metadata.name = str(obj, "name", "");
        model.metadata.tips = str(obj, "tips", "");
        JsonObject license = asObject(obj.get("license"));
        if (license != null) {
            model.metadata.licenseType = str(license, "type", "");
            model.metadata.licenseDescription = str(license, "desc", "");
        }
        if (obj.has("authors") && obj.get("authors").isJsonArray()) {
            for (JsonElement elem : obj.getAsJsonArray("authors")) {
                JsonObject authorObj = asObject(elem);
                if (authorObj == null) {
                    continue;
                }
                RawYsmModel.RawMetadata.Author author = new RawYsmModel.RawMetadata.Author();
                author.name = str(authorObj, "name", "");
                author.role = str(authorObj, "role", "");
                author.comment = str(authorObj, "comment", "");
                JsonObject contacts = asObject(authorObj.get("contact"));
                if (contacts != null) {
                    for (Map.Entry<String, JsonElement> contact : contacts.entrySet()) {
                        author.contacts.put(contact.getKey(), valueAsString(contact.getValue()));
                    }
                }
                String avatarPath = str(authorObj, "avatar", "");
                if (!avatarPath.isEmpty()) {
                    byte[] data = readResource(root, avatarPath, md5Map);
                    if (data != null) {
                        ImageMeta meta = parseImageMeta(data);
                        RawYsmModel.RawImage image = new RawYsmModel.RawImage();
                        image.width = meta.width();
                        image.height = meta.height();
                        image.format = meta.format();
                        image.name = author.name;
                        image.data = data;
                        image.isPng = meta.format() == 2;
                        image.unknownFlag = 1;
                        author.avatar = avatarPath;
                        author.avatarImage = image;
                    }
                }
                model.metadata.authors.add(author);
            }
        }
        JsonObject links = asObject(obj.get("link"));
        if (links != null) {
            for (Map.Entry<String, JsonElement> link : links.entrySet()) {
                model.metadata.links.put(link.getKey(), valueAsString(link.getValue()));
            }
        }
    }

    private static void parsePropertiesJson(RawYsmModel model, JsonObject obj, Path root, Map<String, String> md5Map) {
        model.properties.widthScale = (float) number(obj, "width_scale", 0.7);
        model.properties.heightScale = (float) number(obj, "height_scale", 0.7);
        model.properties.defaultTexture = str(obj, "default_texture", "default");
        model.properties.previewAnimation = str(obj, "preview_animation", "");
        model.properties.isFree = bool(obj, "free", false);
        model.properties.renderLayersFirst = bool(obj, "render_layers_first", false);
        model.properties.allCutout = bool(obj, "all_cutout", false);
        model.properties.disablePreviewRotation = bool(obj, "disable_preview_rotation", false);
        model.properties.guiNoLighting = bool(obj, "gui_no_lighting", false);
        if (obj.has("merge_multiline_expr")) {
            model.properties.mergeMultilineExpr = bool(obj, "merge_multiline_expr", true);
        }
        model.properties.guiForeground = str(obj, "gui_foreground", "");
        model.properties.guiBackground = str(obj, "gui_background", "");

        JsonObject extraAnims = asObject(obj.get("extra_animation"));
        if (extraAnims != null) {
            for (Map.Entry<String, JsonElement> entry : extraAnims.entrySet()) {
                model.properties.extraAnimations.put(entry.getKey(), valueAsString(entry.getValue()));
            }
        }
        if (obj.has("extra_animation_classify") && obj.get("extra_animation_classify").isJsonArray()) {
            for (JsonElement elem : obj.getAsJsonArray("extra_animation_classify")) {
                JsonObject cls = asObject(elem);
                if (cls == null) {
                    continue;
                }
                RawYsmModel.ExtraAnimationClassify classify = new RawYsmModel.ExtraAnimationClassify();
                classify.id = str(cls, "id", "");
                JsonObject extras = asObject(cls.get("extra_animation"));
                if (extras != null) {
                    for (Map.Entry<String, JsonElement> entry : extras.entrySet()) {
                        classify.extras.put(entry.getKey(), valueAsString(entry.getValue()));
                    }
                }
                model.properties.extraAnimationClassifies.add(classify);
            }
        }
        if (obj.has("extra_animation_buttons") && obj.get("extra_animation_buttons").isJsonArray()) {
            for (JsonElement elem : obj.getAsJsonArray("extra_animation_buttons")) {
                JsonObject btnObj = asObject(elem);
                if (btnObj == null) {
                    continue;
                }
                RawYsmModel.ExtraAnimationButton button = new RawYsmModel.ExtraAnimationButton();
                button.id = str(btnObj, "id", "");
                button.name = str(btnObj, "name", "");
                button.description = str(btnObj, "description", "");
                if (btnObj.has("forms") && btnObj.get("forms").isJsonArray()) {
                    for (JsonElement formElem : btnObj.getAsJsonArray("forms")) {
                        JsonObject formObj = asObject(formElem);
                        if (formObj == null) {
                            continue;
                        }
                        RawYsmModel.ConfigForm form = new RawYsmModel.ConfigForm();
                        form.type = str(formObj, "type", "");
                        form.title = str(formObj, "title", "");
                        form.description = str(formObj, "description", "");
                        form.defaultValue = str(formObj, "default_value", "");
                        form.step = (float) number(formObj, "step", 0);
                        form.min = (float) number(formObj, "min", 0);
                        form.max = (float) number(formObj, "max", 0);
                        JsonObject labels = asObject(formObj.get("labels"));
                        if (labels != null) {
                            for (Map.Entry<String, JsonElement> label : labels.entrySet()) {
                                form.labels.put(label.getKey(), valueAsString(label.getValue()));
                            }
                        }
                        button.forms.add(form);
                    }
                }
                model.properties.extraAnimationButtons.add(button);
            }
        }
        loadGuiImage(model, model.properties.guiForeground, "gui_foreground", root, md5Map);
        loadGuiImage(model, model.properties.guiBackground, "gui_background", root, md5Map);
    }

    private static void loadGuiImage(RawYsmModel model, String path, String id, Path root, Map<String, String> md5Map) {
        if (path == null || path.isEmpty()) {
            return;
        }
        byte[] data = readResource(root, path, md5Map);
        if (data == null) {
            data = readResource(root, "background/" + id + ".png", md5Map);
        }
        if (data == null) {
            return;
        }
        ImageMeta meta = parseImageMeta(data);
        RawYsmModel.RawImage image = new RawYsmModel.RawImage();
        image.width = meta.width();
        image.height = meta.height();
        image.format = meta.format();
        image.name = id;
        image.data = data;
        image.isPng = meta.format() == 2;
        image.unknownFlag = 1;
        model.properties.backgroundImages.add(image);
    }

    private static void parsePlayerJson(RawYsmModel model, JsonObject player, Path root, Map<String, String> md5Map) {
        JsonObject modelObj = asObject(player.get("model"));
        if (modelObj != null) {
            if (modelObj.has("main")) {
                byte[] data = readResource(root, modelObj.get("main").getAsString(), md5Map);
                if (data != null) {
                    model.mainEntity.mainModel = parseGeometryJson(data, 1);
                }
            }
            if (modelObj.has("arm")) {
                byte[] data = readResource(root, modelObj.get("arm").getAsString(), md5Map);
                if (data != null) {
                    model.mainEntity.armModel = parseGeometryJson(data, 2);
                }
            }
        }

        if (player.has("texture")) {
            JsonElement texElem = player.get("texture");
            Iterable<JsonElement> textures = texElem.isJsonArray()
                    ? texElem.getAsJsonArray() : List.of(texElem);
            for (JsonElement elem : textures) {
                String path = null;
                JsonObject texObj = asObject(elem);
                if (elem.isJsonPrimitive()) {
                    path = elem.getAsString();
                } else if (texObj != null && texObj.has("uv")) {
                    path = texObj.get("uv").getAsString();
                }
                if (path == null) {
                    continue;
                }
                byte[] data = readResource(root, path, md5Map);
                if (data == null) {
                    continue;
                }
                ImageMeta meta = parseImageMeta(data);
                RawYsmModel.RawTexture texture = new RawYsmModel.RawTexture();
                texture.hash = sha256Hex(data);
                texture.width = meta.width();
                texture.height = meta.height();
                texture.imageFormat = meta.format();
                texture.name = extractFileName(path);
                texture.data = data;
                texture.unknownFlag = 1;
                if (texObj != null) {
                    addSubTexture(texture, texObj, "specular", 2, root, md5Map);
                    addSubTexture(texture, texObj, "normal", 1, root, md5Map);
                }
                model.mainEntity.textures.put(texture.name, texture);
            }
        }

        JsonObject animations = asObject(player.get("animation"));
        if (animations != null) {
            for (Map.Entry<String, JsonElement> entry : animations.entrySet()) {
                byte[] data = readResource(root, valueAsString(entry.getValue()), md5Map);
                if (data == null) {
                    continue;
                }
                RawYsmModel.RawAnimationFile file = parseAnimationsJson(data);
                file.fileHash = sha256Hex(data);
                file.animType = animTypeFromKey(entry.getKey());
                model.mainEntity.animationFiles.put(entry.getKey(), file);
            }
        }
        if (player.has("animation_controllers") && player.get("animation_controllers").isJsonArray()) {
            for (JsonElement elem : player.getAsJsonArray("animation_controllers")) {
                byte[] data = readResource(root, valueAsString(elem), md5Map);
                if (data != null) {
                    parseControllersJson(data, sha256Hex(data), model.mainEntity.animationControllers);
                }
            }
        }
    }

    private static void addSubTexture(RawYsmModel.RawTexture texture, JsonObject obj, String key,
                                      int type, Path root, Map<String, String> md5Map) {
        if (!obj.has(key)) {
            return;
        }
        byte[] data = readResource(root, valueAsString(obj.get(key)), md5Map);
        if (data == null) {
            return;
        }
        ImageMeta meta = parseImageMeta(data);
        RawYsmModel.RawTexture.SubTexture sub = new RawYsmModel.RawTexture.SubTexture();
        sub.specularType = type;
        sub.data = data;
        sub.unknownFlag = 1;
        sub.hash = sha256Hex(data);
        sub.width = meta.width();
        sub.height = meta.height();
        sub.imageFormat = meta.format();
        texture.subTextures.add(sub);
    }

    private static void parseSubEntitiesJson(JsonElement section, Map<String, RawYsmModel.RawSubEntity> target,
                                             String defaultIdentifier, Path root, Map<String, String> md5Map) {
        List<JsonObject> items = new ArrayList<>();
        List<String> identifiers = new ArrayList<>();
        if (section.isJsonArray()) {
            for (JsonElement elem : section.getAsJsonArray()) {
                JsonObject obj = asObject(elem);
                if (obj != null) {
                    items.add(obj);
                    identifiers.add(null);
                }
            }
        } else if (section.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : section.getAsJsonObject().entrySet()) {
                JsonObject obj = asObject(entry.getValue());
                if (obj != null) {
                    items.add(obj);
                    identifiers.add(obj.has("match") ? null : entry.getKey());
                }
            }
        }

        for (int index = 0; index < items.size(); index++) {
            JsonObject item = items.get(index);
            RawYsmModel.RawSubEntity sub = new RawYsmModel.RawSubEntity();
            String mappedId = identifiers.get(index);
            sub.identifier = mappedId != null ? mappedId : defaultIdentifier + "_" + index;
            if (item.has("match")) {
                JsonElement match = item.get("match");
                if (match.isJsonArray()) {
                    JsonArray matches = match.getAsJsonArray();
                    sub.matchIds = new String[matches.size()];
                    for (int i = 0; i < matches.size(); i++) {
                        sub.matchIds[i] = matches.get(i).getAsString();
                    }
                } else if (match.isJsonPrimitive()) {
                    sub.matchIds = new String[]{match.getAsString()};
                }
            }
            if (item.has("model")) {
                byte[] data = readResource(root, item.get("model").getAsString(), md5Map);
                if (data != null) {
                    sub.model = parseGeometryJson(data, 3);
                }
            }
            if (item.has("texture")) {
                JsonObject texObj = asObject(item.get("texture"));
                String path = texObj != null && texObj.has("uv")
                        ? texObj.get("uv").getAsString() : valueAsString(item.get("texture"));
                byte[] data = readResource(root, path, md5Map);
                if (data != null) {
                    ImageMeta meta = parseImageMeta(data);
                    RawYsmModel.RawTexture texture = new RawYsmModel.RawTexture();
                    texture.hash = sha256Hex(data);
                    texture.width = meta.width();
                    texture.height = meta.height();
                    texture.imageFormat = meta.format();
                    texture.name = "base_texture_" + index;
                    texture.data = data;
                    texture.unknownFlag = 1;
                    sub.textures.put(texture.name, texture);
                }
            }
            if (item.has("animation")) {
                byte[] data = readResource(root, item.get("animation").getAsString(), md5Map);
                if (data != null) {
                    RawYsmModel.RawAnimationFile file = parseAnimationsJson(data);
                    file.fileHash = sha256Hex(data);
                    file.animType = animTypeFromKey("extra");
                    sub.animationFiles.put("sub_anim", file);
                }
            }
            target.put(sub.identifier, sub);
        }
    }

    private static void parseGlobalResources(Path root, RawYsmModel model,
                                             Map<String, String> md5Map) {
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(Files::isRegularFile).forEach(path -> {
                String relative = root.relativize(path).toString().replace('\\', '/');
                if (relative.startsWith("sounds/") || relative.endsWith(".ogg")) {
                    byte[] data = readResource(root, relative, md5Map);
                    if (data != null) {
                        model.soundFiles.put(extractFileName(relative),
                                new RawYsmModel.RawDataFile(sha256Hex(data), data));
                    }
                } else if (relative.startsWith("lang/") && relative.endsWith(".json")) {
                    byte[] data = readResource(root, relative, md5Map);
                    if (data == null) {
                        return;
                    }
                    try {
                        JsonObject langJson = asObject(JsonParser.parseString(
                                new String(data, StandardCharsets.UTF_8)));
                        if (langJson == null) {
                            return;
                        }
                        Map<String, String> langMap = new LinkedHashMap<>();
                        for (Map.Entry<String, JsonElement> entry : langJson.entrySet()) {
                            if (entry.getValue().isJsonPrimitive()) {
                                langMap.put(entry.getKey(), entry.getValue().getAsString());
                            }
                        }
                        String locale = relative.substring("lang/".length(), relative.length() - 5);
                        model.languageFiles.put(locale,
                                new RawYsmModel.RawLanguageFile(sha256Hex(data), langMap));
                    } catch (RuntimeException ignored) {
                        // 坏的语言文件跳过，不影响模型主体。
                    }
                } else if (relative.startsWith("functions/") && relative.endsWith(".molang")) {
                    byte[] data = readResource(root, relative, md5Map);
                    if (data != null) {
                        model.functionFiles.put(extractFileName(relative),
                                new RawYsmModel.RawDataFile(sha256Hex(data), data));
                    }
                }
            });
        } catch (IOException ignored) {
            // 某些 zipfs 不允许遍历；引用文件已通过 readResource 读取。
        }
    }

    // ==================== 几何 JSON 烘焙 ====================

    /** 复刻源 YSMFolderDeserializer.parseGeometry + bakeFaceToRaw 的轴翻转/UV/inflate/mirror/旋转。 */
    private static RawYsmModel.RawGeometry parseGeometryJson(byte[] data, int modelType) {
        RawYsmModel.RawGeometry geo = new RawYsmModel.RawGeometry();
        JsonObject root = asObject(JsonParser.parseString(new String(data, StandardCharsets.UTF_8)));
        if (root == null || !root.has("minecraft:geometry")
                || !root.get("minecraft:geometry").isJsonArray()) {
            return geo;
        }
        JsonArray geometries = root.getAsJsonArray("minecraft:geometry");
        if (geometries.isEmpty() || !geometries.get(0).isJsonObject()) {
            return geo;
        }
        JsonObject geoObj = geometries.get(0).getAsJsonObject();
        geo.sha256 = sha256Hex(data);
        geo.modelType = modelType;
        geo.unkFloat1 = 0.7f;
        geo.unkFloat2 = 0.7f;

        JsonObject desc = asObject(geoObj.get("description"));
        if (desc != null) {
            geo.identifier = str(desc, "identifier", "");
            geo.textureWidth = positiveNumber(desc, "texture_width", 64f);
            geo.textureHeight = positiveNumber(desc, "texture_height", 64f);
            geo.visibleBoundsWidth = (float) number(desc, "visible_bounds_width", 0);
            geo.visibleBoundsHeight = (float) number(desc, "visible_bounds_height", 0);
            if (desc.has("visible_bounds_offset") && desc.get("visible_bounds_offset").isJsonArray()) {
                JsonArray offset = desc.getAsJsonArray("visible_bounds_offset");
                geo.visibleBoundsOffset = new float[offset.size()];
                for (int i = 0; i < offset.size(); i++) {
                    geo.visibleBoundsOffset[i] = finite(offset.get(i).getAsFloat());
                }
            } else {
                geo.visibleBoundsOffset = EMPTY_FLOAT;
            }
        }

        if (!geoObj.has("bones") || !geoObj.get("bones").isJsonArray()) {
            return geo;
        }
        for (JsonElement boneElem : geoObj.getAsJsonArray("bones")) {
            JsonObject boneObj = asObject(boneElem);
            if (boneObj == null) {
                continue;
            }
            RawYsmModel.RawBone bone = new RawYsmModel.RawBone();
            bone.name = str(boneObj, "name", "");
            bone.parentName = str(boneObj, "parent", "");
            if (boneObj.has("pivot") && boneObj.get("pivot").isJsonArray()) {
                JsonArray pivot = boneObj.getAsJsonArray("pivot");
                bone.pivot = new float[]{-component(pivot, 0), component(pivot, 1), component(pivot, 2)};
            }
            if (boneObj.has("rotation") && boneObj.get("rotation").isJsonArray()) {
                JsonArray rotation = boneObj.getAsJsonArray("rotation");
                bone.rotation = new float[]{
                        (float) -Math.toRadians(component(rotation, 0)),
                        (float) -Math.toRadians(component(rotation, 1)),
                        (float) Math.toRadians(component(rotation, 2))};
            }

            float boneInflate = (float) number(boneObj, "inflate", 0);
            boolean boneMirror = bool(boneObj, "mirror", false);
            if (boneObj.has("cubes") && boneObj.get("cubes").isJsonArray()) {
                for (JsonElement cubeElem : boneObj.getAsJsonArray("cubes")) {
                    JsonObject cubeObj = asObject(cubeElem);
                    if (cubeObj == null) {
                        continue;
                    }
                    RawYsmModel.RawCube cube = new RawYsmModel.RawCube();
                    float inflate = cubeObj.has("inflate")
                            ? finite(cubeObj.get("inflate").getAsFloat()) : boneInflate;
                    boolean mirror = cubeObj.has("mirror")
                            ? cubeObj.get("mirror").getAsBoolean() : boneMirror;
                    float[] origin = floatArray(cubeObj, "origin", 3);
                    float[] size = floatArray(cubeObj, "size", 3);

                    float x = -origin[0] - size[0] - inflate;
                    float y = origin[1] - inflate;
                    float z = origin[2] - inflate;
                    float w = size[0] + inflate * 2f;
                    float h = size[1] + inflate * 2f;
                    float d = size[2] + inflate * 2f;

                    Matrix4f bake = new Matrix4f();
                    if (cubeObj.has("rotation") || cubeObj.has("pivot")) {
                        float[] cubePivot = floatArray(cubeObj, "pivot", 3);
                        float[] cubeRotation = floatArray(cubeObj, "rotation", 3);
                        bake.translate(-cubePivot[0] / 16f, cubePivot[1] / 16f, cubePivot[2] / 16f);
                        bake.rotateZ((float) Math.toRadians(cubeRotation[2]));
                        bake.rotateY((float) -Math.toRadians(cubeRotation[1]));
                        bake.rotateX((float) -Math.toRadians(cubeRotation[0]));
                        bake.translate(cubePivot[0] / 16f, -cubePivot[1] / 16f, -cubePivot[2] / 16f);
                    }
                    Matrix3f normalMatrix = new Matrix3f();
                    bake.normal(normalMatrix);

                    Map<String, FaceUv> uvs = readFaceUvs(cubeObj.get("uv"), size);
                    bakeCubeFace(cube, uvs, "north", "north", mirror, x, y, z, w, h, d,
                            geo.textureWidth, geo.textureHeight, 0f, 0f, -1f, bake, normalMatrix);
                    bakeCubeFace(cube, uvs, "south", "south", mirror, x, y, z, w, h, d,
                            geo.textureWidth, geo.textureHeight, 0f, 0f, 1f, bake, normalMatrix);
                    bakeCubeFace(cube, uvs, "east", mirror ? "west" : "east", mirror, x, y, z, w, h, d,
                            geo.textureWidth, geo.textureHeight, 1f, 0f, 0f, bake, normalMatrix);
                    bakeCubeFace(cube, uvs, "west", mirror ? "east" : "west", mirror, x, y, z, w, h, d,
                            geo.textureWidth, geo.textureHeight, -1f, 0f, 0f, bake, normalMatrix);
                    bakeCubeFace(cube, uvs, "up", "up", mirror, x, y, z, w, h, d,
                            geo.textureWidth, geo.textureHeight, 0f, 1f, 0f, bake, normalMatrix);
                    bakeCubeFace(cube, uvs, "down", "down", mirror, x, y, z, w, h, d,
                            geo.textureWidth, geo.textureHeight, 0f, -1f, 0f, bake, normalMatrix);
                    bone.cubes.add(cube);
                }
            }
            geo.bones.add(bone);
        }
        return geo;
    }

    private static final float[] EMPTY_FLOAT = new float[0];

    /** 记录 uv/uv_size（像素），避免为了烘焙临时构造 Gson JsonObject。 */
    private record FaceUv(float u, float v, float width, float height) {
    }

    /** JSON 的 uv 既可能是每面对象，也可能是 [uvX, uvY] 的自动展开形式。 */
    private static Map<String, FaceUv> readFaceUvs(JsonElement uvElement, float[] size) {
        Map<String, FaceUv> result = new HashMap<>();
        JsonObject uvObj = asObject(uvElement);
        if (uvObj != null) {
            for (String face : new String[]{"north", "south", "east", "west", "up", "down"}) {
                JsonObject faceObj = asObject(uvObj.get(face));
                if (faceObj == null || !faceObj.has("uv") || !faceObj.has("uv_size")) {
                    continue;
                }
                float[] uv = floatArray(faceObj, "uv", 2);
                float[] uvSize = floatArray(faceObj, "uv_size", 2);
                result.put(face, new FaceUv(uv[0], uv[1], uvSize[0], uvSize[1]));
            }
            return result;
        }
        if (uvElement == null || !uvElement.isJsonArray() || uvElement.getAsJsonArray().size() < 2) {
            return result;
        }
        JsonArray uvArray = uvElement.getAsJsonArray();
        float uvX = finite(uvArray.get(0).getAsFloat());
        float uvY = finite(uvArray.get(1).getAsFloat());
        float dx = (float) Math.floor(size[0]);
        float dy = (float) Math.floor(size[1]);
        float dz = (float) Math.floor(size[2]);
        result.put("north", new FaceUv(uvX + dz, uvY + dz, dx, dy));
        result.put("south", new FaceUv(uvX + dz + dx + dz, uvY + dz, dx, dy));
        result.put("east", new FaceUv(uvX, uvY + dz, dz, dy));
        result.put("west", new FaceUv(uvX + dz + dx, uvY + dz, dz, dy));
        result.put("up", new FaceUv(uvX + dz, uvY, dx, dz));
        result.put("down", new FaceUv(uvX + dz + dx, uvY + dz, dx, -dz));
        return result;
    }

    private static void bakeCubeFace(RawYsmModel.RawCube cube, Map<String, FaceUv> uvs,
                                     String faceType, String uvFaceName, boolean mirror,
                                     float x, float y, float z, float w, float h, float d,
                                     float tw, float th, float nx, float ny, float nz,
                                     Matrix4f bake, Matrix3f normalMatrix) {
        FaceUv uv = uvs.get(uvFaceName);
        if (uv == null || !Float.isFinite(tw) || !Float.isFinite(th) || tw <= 0f || th <= 0f
                || !Float.isFinite(uv.width()) || !Float.isFinite(uv.height())) {
            return;
        }
        float u0 = uv.u() / tw;
        float v0 = uv.v() / th;
        float u1 = (uv.u() + uv.width()) / tw;
        float v1 = (uv.v() + uv.height()) / th;
        if (!mirror) {
            float tmp = u0;
            u0 = u1;
            u1 = tmp;
        }
        if (!Float.isFinite(u0) || !Float.isFinite(u1) || !Float.isFinite(v0) || !Float.isFinite(v1)) {
            return;
        }

        Vector3f normal = new Vector3f(nx, ny, nz).mul(normalMatrix);
        if (!normal.isFinite()) {
            return;
        }
        normal.normalize();

        float x1 = x / 16f, x2 = (x + w) / 16f;
        float y1 = y / 16f, y2 = (y + h) / 16f;
        float z1 = z / 16f, z2 = (z + d) / 16f;
        Vector3f p1 = new Vector3f(x1, y1, z1);
        Vector3f p2 = new Vector3f(x1, y1, z2);
        Vector3f p3 = new Vector3f(x1, y2, z1);
        Vector3f p4 = new Vector3f(x1, y2, z2);
        Vector3f p5 = new Vector3f(x2, y1, z1);
        Vector3f p6 = new Vector3f(x2, y1, z2);
        Vector3f p7 = new Vector3f(x2, y2, z1);
        Vector3f p8 = new Vector3f(x2, y2, z2);

        Vector3f[] corners = switch (faceType) {
            case "west" -> new Vector3f[]{p4, p3, p1, p2};
            case "east" -> new Vector3f[]{p7, p8, p6, p5};
            case "north" -> new Vector3f[]{p3, p7, p5, p1};
            case "south" -> new Vector3f[]{p8, p4, p2, p6};
            case "up" -> new Vector3f[]{p4, p8, p7, p3};
            case "down" -> new Vector3f[]{p1, p5, p6, p2};
            default -> null;
        };
        if (corners == null) {
            return;
        }
        RawYsmModel.RawFace face = new RawYsmModel.RawFace();
        face.normal = new float[]{normal.x(), normal.y(), normal.z()};
        Vector4f transformed = new Vector4f();
        for (int i = 0; i < 4; i++) {
            transformed.set(corners[i].x(), corners[i].y(), corners[i].z(), 1f).mul(bake);
            if (!Float.isFinite(transformed.x()) || !Float.isFinite(transformed.y())
                    || !Float.isFinite(transformed.z())) {
                return;
            }
            face.positions[i] = new float[]{transformed.x(), transformed.y(), transformed.z()};
        }
        face.u = new float[]{u0, u1, u1, u0};
        face.v = new float[]{v0, v0, v1, v1};
        cube.faces.add(face);
    }

    // ==================== 动画 JSON ====================

    private static RawYsmModel.RawAnimationFile parseAnimationsJson(byte[] data) {
        RawYsmModel.RawAnimationFile file = new RawYsmModel.RawAnimationFile();
        JsonObject root = asObject(JsonParser.parseString(new String(data, StandardCharsets.UTF_8)));
        if (root == null || !root.has("animations") || !root.get("animations").isJsonObject()) {
            return file;
        }
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("animations").entrySet()) {
            JsonObject animObj = asObject(entry.getValue());
            if (animObj == null) {
                continue;
            }
            RawYsmModel.RawAnimation anim = new RawYsmModel.RawAnimation();
            anim.name = entry.getKey();
            anim.length = (float) number(animObj, "animation_length", Double.POSITIVE_INFINITY);
            if (animObj.has("loop")) {
                String loop = valueAsString(animObj.get("loop"));
                if ("true".equals(loop)) {
                    anim.loopMode = 1;
                } else if ("hold_on_last_frame".equals(loop)) {
                    anim.loopMode = 3;
                }
            } else {
                anim.loopMode = 2;
            }
            if (animObj.has("blend_weight")) {
                JsonElement weight = animObj.get("blend_weight");
                anim.blendWeight = weight.isJsonPrimitive() && weight.getAsJsonPrimitive().isNumber()
                        ? weight.getAsFloat() : valueAsString(weight);
            }
            JsonObject bones = asObject(animObj.get("bones"));
            if (bones != null) {
                for (Map.Entry<String, JsonElement> boneEntry : bones.entrySet()) {
                    JsonObject boneObj = asObject(boneEntry.getValue());
                    if (boneObj == null) {
                        continue;
                    }
                    RawYsmModel.RawBoneAnimation boneAnim = new RawYsmModel.RawBoneAnimation();
                    boneAnim.boneName = boneEntry.getKey();
                    parseChannelJson(boneObj, "rotation", boneAnim.rotation);
                    parseChannelJson(boneObj, "position", boneAnim.position);
                    parseChannelJson(boneObj, "scale", boneAnim.scale);
                    anim.boneAnimations.add(boneAnim);
                }
            }
            JsonObject timeline = asObject(animObj.get("timeline"));
            if (timeline != null) {
                for (Map.Entry<String, JsonElement> tlEntry : timeline.entrySet()) {
                    float timestamp = parseFloatOrSkip(tlEntry.getKey());
                    if (timestamp < 0f) {
                        continue;
                    }
                    RawYsmModel.RawTimelineEvent event = new RawYsmModel.RawTimelineEvent();
                    event.timestamp = timestamp;
                    JsonElement value = tlEntry.getValue();
                    Iterable<JsonElement> events = value.isJsonArray()
                            ? value.getAsJsonArray() : List.of(value);
                    for (JsonElement e : events) {
                        event.events.add(valueAsString(e));
                    }
                    anim.timelineEvents.add(event);
                }
            }
            JsonObject soundEffects = asObject(animObj.get("sound_effects"));
            if (soundEffects != null) {
                for (Map.Entry<String, JsonElement> sfxEntry : soundEffects.entrySet()) {
                    float timestamp = parseFloatOrSkip(sfxEntry.getKey());
                    if (timestamp < 0f) {
                        continue;
                    }
                    JsonObject sfxObj = asObject(sfxEntry.getValue());
                    if (sfxObj == null) {
                        continue;
                    }
                    RawYsmModel.RawSoundEffect effect = new RawYsmModel.RawSoundEffect();
                    effect.timestamp = timestamp;
                    effect.effectName = str(sfxObj, "effect", "");
                    anim.soundEffects.add(effect);
                }
            }
            file.animations.put(anim.name, anim);
        }
        return file;
    }

    private static void parseChannelJson(JsonObject boneObj, String channel,
                                         List<RawYsmModel.RawKeyframe> target) {
        if (!boneObj.has(channel)) {
            return;
        }
        JsonElement channelElem = boneObj.get(channel);
        JsonObject keyframes = asObject(channelElem);
        if (keyframes == null) {
            RawYsmModel.RawKeyframe keyframe = new RawYsmModel.RawKeyframe();
            keyframe.timestamp = 0f;
            keyframe.postData = molangArray(channelElem);
            target.add(keyframe);
            return;
        }
        List<Map.Entry<String, JsonElement>> sorted = new ArrayList<>(keyframes.entrySet());
        sorted.sort(Comparator.comparingDouble(e -> parseFloatOrSkip(e.getKey())));
        for (Map.Entry<String, JsonElement> entry : sorted) {
            float timestamp = parseFloatOrSkip(entry.getKey());
            if (timestamp < 0f || !Float.isFinite(timestamp)) {
                continue;
            }
            RawYsmModel.RawKeyframe keyframe = new RawYsmModel.RawKeyframe();
            keyframe.timestamp = timestamp;
            JsonElement value = entry.getValue();
            JsonObject valueObj = asObject(value);
            if (valueObj == null) {
                keyframe.postData = molangArray(value);
                target.add(keyframe);
                continue;
            }
            if (valueObj.has("lerp_mode")) {
                String mode = valueAsString(valueObj.get("lerp_mode"));
                if ("catmullrom".equals(mode)) {
                    keyframe.interpolationMode = 2;
                } else if ("step".equals(mode)) {
                    keyframe.interpolationMode = 1;
                }
            } else {
                keyframe.interpolationMode = 1;
            }
            if (valueObj.has("pre") && valueObj.has("post")) {
                keyframe.hasPre = true;
                keyframe.preData = molangArray(valueObj.get("pre"));
                keyframe.postData = molangArray(valueObj.get("post"));
            } else {
                JsonElement data = valueObj.has("post") ? valueObj.get("post")
                        : valueObj.has("pre") ? valueObj.get("pre") : value;
                keyframe.postData = molangArray(data);
            }
            target.add(keyframe);
        }
    }

    /** Molang 数值/表达式统一放进长度 3 的 Object[]；元素为 Float 或 String。 */
    private static Object[] molangArray(JsonElement element) {
        Object[] data = new Object[]{0f, 0f, 0f};
        if (element == null || element.isJsonNull()) {
            return data;
        }
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (int i = 0; i < Math.min(3, array.size()); i++) {
                data[i] = molangValue(array.get(i));
            }
        } else {
            Object value = molangValue(element);
            data[0] = value;
            data[1] = value;
            data[2] = value;
        }
        return data;
    }

    private static Object molangValue(JsonElement element) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            float value = element.getAsFloat();
            return Float.isFinite(value) ? value : 0f;
        }
        return valueAsString(element);
    }

    private static void parseControllersJson(byte[] data, String fileHash,
                                             Map<String, RawYsmModel.RawAnimationController> target) {
        JsonObject root = asObject(JsonParser.parseString(new String(data, StandardCharsets.UTF_8)));
        if (root == null || !root.has("animation_controllers")
                || !root.get("animation_controllers").isJsonObject()) {
            return;
        }
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("animation_controllers").entrySet()) {
            JsonObject acObj = asObject(entry.getValue());
            if (acObj == null) {
                continue;
            }
            RawYsmModel.RawAnimationController controller = new RawYsmModel.RawAnimationController();
            controller.animationName = entry.getKey();
            controller.initialState = str(acObj, "initial_state", "");
            controller.hash = fileHash;
            JsonObject states = asObject(acObj.get("states"));
            if (states == null) {
                target.put(controller.animationName, controller);
                continue;
            }
            for (Map.Entry<String, JsonElement> stateEntry : states.entrySet()) {
                JsonObject stateObj = asObject(stateEntry.getValue());
                if (stateObj == null) {
                    continue;
                }
                RawYsmModel.RawControllerState state = new RawYsmModel.RawControllerState();
                state.name = stateEntry.getKey();
                if (stateObj.has("animations") && stateObj.get("animations").isJsonArray()) {
                    for (JsonElement animElem : stateObj.getAsJsonArray("animations")) {
                        if (animElem.isJsonPrimitive()) {
                            state.animations.put(animElem.getAsString(), "");
                        } else {
                            JsonObject animObj = asObject(animElem);
                            if (animObj != null) {
                                for (Map.Entry<String, JsonElement> a : animObj.entrySet()) {
                                    state.animations.put(a.getKey(), valueAsString(a.getValue()));
                                }
                            }
                        }
                    }
                }
                if (stateObj.has("transitions") && stateObj.get("transitions").isJsonArray()) {
                    for (JsonElement transition : stateObj.getAsJsonArray("transitions")) {
                        JsonObject transitionObj = asObject(transition);
                        if (transitionObj != null) {
                            for (Map.Entry<String, JsonElement> t : transitionObj.entrySet()) {
                                state.transitions.put(t.getKey(), valueAsString(t.getValue()));
                            }
                        }
                    }
                }
                if (stateObj.has("on_entry") && stateObj.get("on_entry").isJsonArray()) {
                    for (JsonElement e : stateObj.getAsJsonArray("on_entry")) {
                        state.onEntry.add(valueAsString(e));
                    }
                }
                if (stateObj.has("on_exit") && stateObj.get("on_exit").isJsonArray()) {
                    for (JsonElement e : stateObj.getAsJsonArray("on_exit")) {
                        state.onExit.add(valueAsString(e));
                    }
                }
                if (stateObj.has("sound_effects") && stateObj.get("sound_effects").isJsonArray()) {
                    for (JsonElement e : stateObj.getAsJsonArray("sound_effects")) {
                        JsonObject effectObj = asObject(e);
                        state.soundEffects.add(effectObj != null
                                ? str(effectObj, "effect", "") : valueAsString(e));
                    }
                }
                if (stateObj.has("blend_transition")) {
                    JsonElement blend = stateObj.get("blend_transition");
                    if (blend.isJsonPrimitive() && blend.getAsJsonPrimitive().isNumber()) {
                        state.blendTransitionValue = blend.getAsFloat();
                    } else {
                        JsonObject blendObj = asObject(blend);
                        if (blendObj != null) {
                            for (Map.Entry<String, JsonElement> b : blendObj.entrySet()) {
                                float key = parseFloatOrSkip(b.getKey());
                                float value = b.getValue().getAsFloat();
                                if (key >= 0f && Float.isFinite(value)) {
                                    state.blendTransitions.put(key, value);
                                }
                            }
                        }
                    }
                }
                controller.states.add(state);
            }
            target.put(controller.animationName, controller);
        }
    }

    // ==================== 现代二进制 .ysm ====================

    private static RawYsmModel parseBinary(byte[] data, int format, int offset) throws IOException {
        ByteReader reader = new ByteReader(data);
        reader.skip(offset + 4); // garbage 头（若有）+ format
        RawYsmModel model = new RawYsmModel();
        model.formatVersion = format;

        parseSoundFilesBinary(reader, model, format);
        parseFunctionFilesBinary(reader, model);
        parseLanguageFilesBinary(reader, model);

        if (format < 26) {
            int subEntityCount = checkedCount(reader.varInt(), reader);
            for (int i = 0; i < subEntityCount; i++) {
                parseSubEntityBinary(reader, model.vehicles, "SubEntity", i, format);
            }
            reader.varInt(); // footerFlag，通常为 0
        } else {
            int vehicleCount = checkedCount(reader.varInt(), reader);
            for (int i = 0; i < vehicleCount; i++) {
                parseSubEntityBinary(reader, model.vehicles, "Vehicle", i, format);
            }
            int projectileCount = checkedCount(reader.varInt(), reader);
            for (int i = 0; i < projectileCount; i++) {
                parseSubEntityBinary(reader, model.projectiles, "Projectile", i, format);
            }
        }
        if (reader.varInt() != 1) {
            throw new IOException("Expected 1 after sub entities");
        }

        int animationCount = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < animationCount; i++) {
            int type = reader.varInt();
            String hash = reader.string();
            RawYsmModel.RawAnimationFile file = parseAnimationsBinary(reader, format);
            file.animType = type;
            file.fileHash = hash;
            model.mainEntity.animationFiles.put(animKeyFromType(type), file);
        }

        parseControllersBinary(reader, model.mainEntity.animationControllers, format);
        parseTextureFilesBinary(reader, model.mainEntity.textures);

        int modelCount = checkedCount(reader.varInt(), reader);
        List<RawYsmModel.RawGeometry> geometries = new ArrayList<>();
        for (int i = 0; i < modelCount; i++) {
            int type = reader.varInt();
            String hash = reader.string();
            RawYsmModel.RawGeometry geometry = parseModelsBinary(reader, format);
            geometry.sha256 = hash;
            geometry.modelType = type;
            geometries.add(geometry);
        }
        assignMainModels(model, geometries);

        parseYsmJsonBinary(reader, model, format);
        parseFooterBinary(reader, model, format);
        return model;
    }

    private static void parseSoundFilesBinary(ByteReader reader, RawYsmModel model, int format) throws IOException {
        int count = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < count; i++) {
            String name = reader.string();
            String hash = format > 15 ? reader.string() : "";
            model.soundFiles.put(name, new RawYsmModel.RawDataFile(hash, reader.byteArray()));
        }
    }

    private static void parseFunctionFilesBinary(ByteReader reader, RawYsmModel model) throws IOException {
        int count = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < count; i++) {
            String name = reader.string();
            String hash = reader.string();
            model.functionFiles.put(name, new RawYsmModel.RawDataFile(hash, reader.byteArray()));
        }
    }

    private static void parseLanguageFilesBinary(ByteReader reader, RawYsmModel model) throws IOException {
        int count = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < count; i++) {
            String name = reader.string();
            String hash = reader.string();
            int nodes = checkedCount(reader.varInt(), reader);
            Map<String, String> entries = new LinkedHashMap<>();
            for (int j = 0; j < nodes; j++) {
                entries.put(reader.string(), reader.string());
            }
            model.languageFiles.put(name, new RawYsmModel.RawLanguageFile(hash, entries));
        }
    }

    private static void parseSubEntityBinary(ByteReader reader,
                                             Map<String, RawYsmModel.RawSubEntity> target,
                                             String category, int index, int format) throws IOException {
        RawYsmModel.RawSubEntity sub = new RawYsmModel.RawSubEntity();
        if (format <= 26) {
            sub.identifier = reader.string();
        } else {
            sub.identifier = category + "_" + index;
        }
        int animationCount = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < animationCount; i++) {
            String hash = reader.string();
            RawYsmModel.RawAnimationFile file = parseAnimationsBinary(reader, format);
            file.fileHash = hash;
            sub.animationFiles.put(category, file);
        }
        if (reader.varInt() != 0) {
            throw new IOException("Expected separator 0 in sub entity");
        }
        RawYsmModel.RawTexture base = new RawYsmModel.RawTexture();
        base.hash = reader.string();
        base.data = reader.byteArray();
        base.width = reader.varInt();
        base.height = reader.varInt();
        base.imageFormat = reader.varInt();
        base.unknownFlag = reader.varInt();
        base.name = "base_texture_" + index;
        sub.textures.put(base.name, base);

        int subTextureCount = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < subTextureCount; i++) {
            RawYsmModel.RawTexture.SubTexture subTex = new RawYsmModel.RawTexture.SubTexture();
            subTex.specularType = reader.varInt();
            subTex.hash = reader.string();
            subTex.data = reader.byteArray();
            subTex.width = reader.varInt();
            subTex.height = reader.varInt();
            subTex.imageFormat = reader.varInt();
            subTex.unknownFlag = reader.varInt();
            base.subTextures.add(subTex);
        }
        String modelHash = reader.string();
        sub.model = parseModelsBinary(reader, format);
        sub.model.sha256 = modelHash;
        if (format > 26) {
            reader.varInt(); // footerFlag，通常为 1
            sub.identifier = reader.string();
        }
        target.put(sub.identifier, sub);
    }

    private static RawYsmModel.RawGeometry parseModelsBinary(ByteReader reader, int format) throws IOException {
        RawYsmModel.RawGeometry geo = new RawYsmModel.RawGeometry();
        int boneCount = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < boneCount; i++) {
            RawYsmModel.RawBone bone = new RawYsmModel.RawBone();
            bone.parentName = reader.string();
            int cubeCount = checkedCount(reader.varInt(), reader);
            for (int j = 0; j < cubeCount; j++) {
                RawYsmModel.RawCube cube = new RawYsmModel.RawCube();
                int faceCount = checkedCount(reader.varInt(), reader);
                for (int k = 0; k < faceCount; k++) {
                    RawYsmModel.RawFace face = new RawYsmModel.RawFace();
                    face.normal = readVector3(reader);
                    for (int v = 0; v < 4; v++) {
                        face.positions[v] = readVector3(reader);
                        face.u[v] = sanitizeFloat(reader.float32());
                        face.v[v] = sanitizeFloat(reader.float32());
                    }
                    cube.faces.add(face);
                }
                cube.unkInt1 = reader.varInt();
                cube.unkInt2 = reader.varInt();
                cube.unkInt3 = reader.varInt();
                bone.cubes.add(cube);
            }
            bone.name = reader.string();
            bone.unkPad1 = reader.varInt();
            bone.unkPad2 = reader.varInt();
            bone.unkPad3 = reader.varInt();
            bone.unkPad4 = reader.varInt();
            bone.unkPad5 = reader.varInt();
            bone.pivot = readVector3(reader);
            bone.rotation = readVector3(reader);
            geo.bones.add(bone);
        }
        geo.identifier = reader.string();
        geo.textureHeight = sanitizeFloat(reader.float32());
        geo.textureWidth = sanitizeFloat(reader.float32());
        geo.visibleBoundsHeight = sanitizeFloat(reader.float32());
        geo.visibleBoundsWidth = sanitizeFloat(reader.float32());
        int offsetSize = reader.varInt();
        if (offsetSize < 0 || offsetSize > reader.remaining() / 4) {
            throw new IOException("Bad visibleBoundsOffsetSize: " + offsetSize);
        }
        geo.visibleBoundsOffset = new float[offsetSize];
        for (int i = 0; i < offsetSize; i++) {
            geo.visibleBoundsOffset[i] = sanitizeFloat(reader.float32());
        }
        geo.unkFloat1 = sanitizeFloat(reader.float32());
        geo.unkFloat2 = sanitizeFloat(reader.float32());
        if (reader.varInt() > 0) {
            skipLegacyYsmInfo(reader);
        }
        geo.footerPad1 = reader.varInt();
        geo.footerPad2 = reader.varInt();
        geo.footerPad3 = reader.varInt();
        return geo;
    }

    /**
     * 兼容几何内的 legacy info 块（格式 16+ 也可能出现）。源实现把这段写进
     * 全局 model；这里只消费字节以推进游标，现代 ysmJson 段才是权威元数据。
     */
    private static void skipLegacyYsmInfo(ByteReader reader) throws IOException {
        reader.string(); // name
        reader.string(); // tips
        int extraAnimations = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < extraAnimations; i++) {
            reader.string();
        }
        int authors = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < authors; i++) {
            reader.string();
        }
        reader.string(); // licenseType
        reader.varInt(); // isFree
    }

    private static float[] readVector3(ByteReader reader) throws IOException {
        return new float[]{sanitizeFloat(reader.float32()), sanitizeFloat(reader.float32()),
                sanitizeFloat(reader.float32())};
    }

    private static float sanitizeFloat(float value) {
        return Float.isFinite(value) ? value : 0f;
    }

    private static RawYsmModel.RawAnimationFile parseAnimationsBinary(ByteReader reader, int format)
            throws IOException {
        RawYsmModel.RawAnimationFile file = new RawYsmModel.RawAnimationFile();
        int count = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < count; i++) {
            RawYsmModel.RawAnimation animation = new RawYsmModel.RawAnimation();
            animation.name = reader.string();
            animation.length = sanitizeFloat(reader.float32() / 20f);
            animation.loopMode = reader.varInt();
            if (format > 9) {
                animation.unkInt1 = reader.varInt();
                animation.unkInt2 = reader.varInt();
                int blendWeights = checkedCount(reader.varInt(), reader);
                for (int j = 0; j < blendWeights; j++) {
                    int datatype = reader.u8();
                    if (datatype == 1) {
                        animation.blendWeight = sanitizeFloat(reader.float32());
                    } else if (datatype == 2) {
                        animation.blendWeight = reader.string();
                    }
                }
                animation.unkInt4 = reader.varInt();
            }
            int boneCount = checkedCount(reader.varInt(), reader);
            for (int j = 0; j < boneCount; j++) {
                RawYsmModel.RawBoneAnimation boneAnim = new RawYsmModel.RawBoneAnimation();
                boneAnim.boneName = reader.string();
                parseChannelBinary(reader, boneAnim.rotation);
                parseChannelBinary(reader, boneAnim.position);
                parseChannelBinary(reader, boneAnim.scale);
                animation.boneAnimations.add(boneAnim);
            }
            int timelineGroups = checkedCount(reader.varInt(), reader);
            for (int j = 0; j < timelineGroups; j++) {
                RawYsmModel.RawTimelineEvent event = new RawYsmModel.RawTimelineEvent();
                int events = checkedCount(reader.varInt(), reader);
                for (int k = 0; k < events; k++) {
                    event.events.add(reader.string());
                }
                event.timestamp = sanitizeFloat(reader.float32() / 20f);
                animation.timelineEvents.add(event);
            }
            if (format > 9) {
                int soundEffects = checkedCount(reader.varInt(), reader);
                for (int j = 0; j < soundEffects; j++) {
                    RawYsmModel.RawSoundEffect effect = new RawYsmModel.RawSoundEffect();
                    effect.effectName = reader.string();
                    effect.timestamp = sanitizeFloat(reader.float32() / 20f);
                    animation.soundEffects.add(effect);
                }
            }
            file.animations.put(animation.name, animation);
        }
        return file;
    }

    private static void parseChannelBinary(ByteReader reader, List<RawYsmModel.RawKeyframe> target)
            throws IOException {
        int count = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < count; i++) {
            float timestamp = reader.float32() / 20f;
            int interpolation = reader.varInt();
            Object[] first = readMolangTriple(reader);
            boolean hasPre = reader.varInt() > 0;
            RawYsmModel.RawKeyframe keyframe = new RawYsmModel.RawKeyframe();
            if (!Float.isFinite(timestamp)) {
                // 跳过 NaN/Inf 关键帧，但仍完整消费其数据。
                if (hasPre) {
                    readMolangTriple(reader);
                }
                continue;
            }
            keyframe.timestamp = timestamp;
            keyframe.interpolationMode = interpolation;
            if (hasPre) {
                keyframe.postData = readMolangTriple(reader);
                keyframe.preData = first;
                keyframe.hasPre = true;
            } else {
                keyframe.postData = first;
            }
            target.add(keyframe);
        }
    }

    /** datatype: 1=float, 2=string；其他值源实现留 null，这里同样保留。 */
    private static Object[] readMolangTriple(ByteReader reader) throws IOException {
        Object[] values = new Object[3];
        for (int i = 0; i < 3; i++) {
            int datatype = reader.u8();
            if (datatype == 1) {
                values[i] = sanitizeFloat(reader.float32());
            } else if (datatype == 2) {
                values[i] = reader.string();
            }
        }
        return values;
    }

    private static void parseControllersBinary(ByteReader reader,
                                               Map<String, RawYsmModel.RawAnimationController> target,
                                               int format) throws IOException {
        int controllerCount = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < controllerCount; i++) {
            RawYsmModel.RawAnimationController controller = new RawYsmModel.RawAnimationController();
            if (format <= 15) {
                controller.legacyUnknownInt = reader.varInt();
                controller.name = "legacy_controller_" + i;
            } else {
                controller.name = reader.string();
                controller.hash = reader.string();
            }
            int animationCount = checkedCount(reader.varInt(), reader);
            for (int j = 0; j < animationCount; j++) {
                RawYsmModel.RawAnimationController entry = new RawYsmModel.RawAnimationController();
                entry.animationName = reader.string();
                entry.initialState = reader.string();
                entry.name = controller.name;
                entry.hash = controller.hash;
                entry.legacyUnknownInt = controller.legacyUnknownInt;
                int states = checkedCount(reader.varInt(), reader);
                for (int s = 0; s < states; s++) {
                    RawYsmModel.RawControllerState state = new RawYsmModel.RawControllerState();
                    state.name = reader.string();
                    int animations = checkedCount(reader.varInt(), reader);
                    for (int k = 0; k < animations; k++) {
                        state.animations.put(reader.string(), reader.string());
                    }
                    int transitions = checkedCount(reader.varInt(), reader);
                    for (int k = 0; k < transitions; k++) {
                        state.transitions.put(reader.string(), reader.string());
                    }
                    int onEntry = checkedCount(reader.varInt(), reader);
                    for (int k = 0; k < onEntry; k++) {
                        state.onEntry.add(reader.string());
                    }
                    int onExit = checkedCount(reader.varInt(), reader);
                    for (int k = 0; k < onExit; k++) {
                        state.onExit.add(reader.string());
                    }
                    if (reader.varInt() != 0) {
                        state.blendTransitionValue = sanitizeFloat(reader.float32());
                    } else {
                        int blendTransitions = checkedCount(reader.varInt(), reader);
                        for (int k = 0; k < blendTransitions; k++) {
                            float key = sanitizeFloat(reader.float32());
                            float value = sanitizeFloat(reader.float32());
                            if (Float.isFinite(key)) {
                                state.blendTransitions.put(key, value);
                            }
                        }
                    }
                    state.blendViaShortestPath = reader.varInt() != 0;
                    if (format > 26) {
                        int soundEffects = checkedCount(reader.varInt(), reader);
                        for (int k = 0; k < soundEffects; k++) {
                            state.soundEffects.add(reader.string());
                        }
                    }
                    entry.states.add(state);
                }
                target.put(entry.animationName, entry);
            }
        }
    }

    private static void parseTextureFilesBinary(ByteReader reader,
                                                Map<String, RawYsmModel.RawTexture> target) throws IOException {
        int count = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < count; i++) {
            RawYsmModel.RawTexture texture = new RawYsmModel.RawTexture();
            texture.name = reader.string();
            texture.hash = reader.string();
            texture.data = reader.byteArray();
            texture.width = reader.varInt();
            texture.height = reader.varInt();
            texture.imageFormat = reader.varInt();
            texture.unknownFlag = reader.varInt();
            int subTextures = checkedCount(reader.varInt(), reader);
            for (int j = 0; j < subTextures; j++) {
                RawYsmModel.RawTexture.SubTexture sub = new RawYsmModel.RawTexture.SubTexture();
                sub.specularType = reader.varInt();
                sub.hash = reader.string();
                sub.data = reader.byteArray();
                sub.width = reader.varInt();
                sub.height = reader.varInt();
                sub.imageFormat = reader.varInt();
                sub.unknownFlag = reader.varInt();
                texture.subTextures.add(sub);
            }
            target.put(texture.name, texture);
        }
    }

    private static void assignMainModels(RawYsmModel model, List<RawYsmModel.RawGeometry> geometries)
            throws IOException {
        for (RawYsmModel.RawGeometry geometry : geometries) {
            switch (geometry.modelType) {
                case 1 -> model.mainEntity.mainModel = geometry;
                case 2 -> model.mainEntity.armModel = geometry;
                case 3 -> {
                    RawYsmModel.RawSubEntity sub = new RawYsmModel.RawSubEntity();
                    sub.identifier = "minecraft:arrow";
                    sub.model = geometry;
                    model.projectiles.put(sub.identifier, sub);
                }
                default -> throw new IOException("Unknown model type: " + geometry.modelType);
            }
        }
    }

    private static void parseYsmJsonBinary(ByteReader reader, RawYsmModel model, int format)
            throws IOException {
        model.properties.sha256 = reader.string();
        int isNewVersion = reader.varInt();
        if (isNewVersion != 0) {
            model.metadata.name = reader.string();
            model.metadata.tips = reader.string();
            model.metadata.licenseType = reader.string();
            model.metadata.licenseDescription = reader.string();
            int authors = checkedCount(reader.varInt(), reader);
            for (int i = 0; i < authors; i++) {
                RawYsmModel.RawMetadata.Author author = new RawYsmModel.RawMetadata.Author();
                author.name = reader.string();
                author.role = reader.string();
                int contacts = checkedCount(reader.varInt(), reader);
                for (int j = 0; j < contacts; j++) {
                    author.contacts.put(reader.string(), reader.string());
                }
                author.comment = reader.string();
                model.metadata.authors.add(author);
            }
            int links = checkedCount(reader.varInt(), reader);
            for (int i = 0; i < links; i++) {
                model.metadata.links.put(reader.string(), reader.string());
            }
        }
        model.properties.widthScale = sanitizeFloat(reader.float32());
        model.properties.heightScale = sanitizeFloat(reader.float32());
        int extraAnimations = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < extraAnimations; i++) {
            model.properties.extraAnimations.put(reader.string(), reader.string());
        }
        if (format > 9) {
            int buttons = checkedCount(reader.varInt(), reader);
            for (int i = 0; i < buttons; i++) {
                RawYsmModel.ExtraAnimationButton button = new RawYsmModel.ExtraAnimationButton();
                button.id = reader.string();
                button.name = reader.string();
                reader.varInt(); // buttonPadding
                int forms = checkedCount(reader.varInt(), reader);
                for (int j = 0; j < forms; j++) {
                    RawYsmModel.ConfigForm form = new RawYsmModel.ConfigForm();
                    form.type = reader.string();
                    form.title = reader.string();
                    form.description = reader.string();
                    form.defaultValue = reader.string();
                    form.step = sanitizeFloat(reader.float32());
                    form.min = sanitizeFloat(reader.float32());
                    form.max = sanitizeFloat(reader.float32());
                    int labels = checkedCount(reader.varInt(), reader);
                    for (int k = 0; k < labels; k++) {
                        form.labels.put(reader.string(), reader.string());
                    }
                    button.forms.add(form);
                }
                model.properties.extraAnimationButtons.add(button);
            }
            int classifies = checkedCount(reader.varInt(), reader);
            for (int i = 0; i < classifies; i++) {
                RawYsmModel.ExtraAnimationClassify classify = new RawYsmModel.ExtraAnimationClassify();
                classify.id = reader.string();
                int extras = checkedCount(reader.varInt(), reader);
                for (int j = 0; j < extras; j++) {
                    classify.extras.put(reader.string(), reader.string());
                }
                model.properties.extraAnimationClassifies.add(classify);
            }
        }
        model.properties.defaultTexture = reader.string();
        model.properties.previewAnimation = reader.string();
        model.properties.isFree = reader.varInt() != 0;
        if (format > 4) {
            model.properties.renderLayersFirst = reader.varInt() != 0;
        }
        if (format >= 15) {
            model.properties.allCutout = reader.varInt() != 0;
            model.properties.disablePreviewRotation = reader.varInt() != 0;
        }
        if (format > 15) {
            model.properties.guiNoLighting = reader.varInt() != 0;
            if (format >= 32) {
                model.properties.mergeMultilineExpr = reader.varInt() != 0;
            }
            model.properties.guiForeground = reader.string();
            model.properties.guiBackground = reader.string();
            int avatars = checkedCount(reader.varInt(), reader);
            for (int i = 0; i < avatars; i++) {
                RawYsmModel.RawImage avatar = readImageBinary(reader);
                avatar.isPng = avatar.format == 2;
                if (i < model.metadata.authors.size()) {
                    model.metadata.authors.get(i).avatar = avatar.name;
                    model.metadata.authors.get(i).avatarImage = avatar;
                } else {
                    model.metadata.extraAvatars.add(avatar);
                }
            }
        }
        int backgrounds = checkedCount(reader.varInt(), reader);
        for (int i = 0; i < backgrounds; i++) {
            model.properties.backgroundImages.add(readImageBinary(reader));
        }
    }

    private static RawYsmModel.RawImage readImageBinary(ByteReader reader) throws IOException {
        RawYsmModel.RawImage image = new RawYsmModel.RawImage();
        image.name = reader.string();
        image.data = reader.byteArray();
        image.width = reader.varInt();
        image.height = reader.varInt();
        image.format = reader.varInt();
        image.unknownFlag = reader.varInt();
        return image;
    }

    /** footer 位于末尾且不同版本字段不一；失败不影响已经读出的模型主体。 */
    private static void parseFooterBinary(ByteReader reader, RawYsmModel model, int format) {
        try {
            if (format > 26) {
                model.footer.version = reader.varInt();
            }
            model.footer.unkInt1 = reader.varInt();
            model.footer.rand = reader.string();
            model.footer.time = reader.varLong();
            model.footer.extra = reader.string();
            if (format >= 24) {
                model.footer.unkInt2 = reader.varInt();
            }
        } catch (IOException | RuntimeException ignored) {
            // 与源实现一致：footer 读取异常只记录，模型仍然返回。
        }
    }

    /** 文件给出的条目数必须小于剩余字节数（每条至少占 1 字节），避免 OOM 与死循环。 */
    private static int checkedCount(int count, ByteReader reader) throws IOException {
        if (count < 0 || count > reader.remaining()) {
            throw new IOException("Bad YSM count: " + count + ", remaining=" + reader.remaining());
        }
        return count;
    }

    /** 与源 YSMByteBuf 等价的小端读取器，不依赖 Netty。 */
    private static final class ByteReader {
        private final byte[] data;
        private int pos;

        ByteReader(byte[] data) {
            this.data = data;
        }

        int remaining() {
            return data.length - pos;
        }

        void skip(int count) throws IOException {
            require(count);
            pos += count;
        }

        private void require(int count) throws IOException {
            if (count < 0 || count > remaining()) {
                throw new IOException("Unexpected end of YSM data at " + pos);
            }
        }

        int u8() throws IOException {
            require(1);
            return data[pos++] & 0xFF;
        }

        int varInt() throws IOException {
            int value = 0;
            for (int i = 0; i < 5; i++) {
                int current = u8();
                if (i == 4 && (current & 0xF0) != 0) {
                    throw new IOException("VarInt too big");
                }
                value |= (current & 0x7F) << (7 * i);
                if ((current & 0x80) == 0) {
                    return value;
                }
            }
            throw new IOException("VarInt too big");
        }

        long varLong() throws IOException {
            long value = 0L;
            for (int i = 0; i < 10; i++) {
                int current = u8();
                if (i == 9 && (current & 0xFE) != 0) {
                    throw new IOException("VarLong too big");
                }
                value |= (long) (current & 0x7F) << (7 * i);
                if ((current & 0x80) == 0) {
                    return value;
                }
            }
            throw new IOException("VarLong too big");
        }

        float float32() throws IOException {
            require(4);
            int bits = (data[pos] & 0xFF) | ((data[pos + 1] & 0xFF) << 8)
                    | ((data[pos + 2] & 0xFF) << 16) | ((data[pos + 3] & 0xFF) << 24);
            pos += 4;
            return Float.intBitsToFloat(bits);
        }

        byte[] byteArray() throws IOException {
            int length = varInt();
            if (length == 0) {
                return EMPTY;
            }
            if (length < 0 || length > MAX_ARRAY_BYTES || length > remaining()) {
                throw new IOException("Bad byte array length: " + length);
            }
            byte[] bytes = new byte[length];
            System.arraycopy(data, pos, bytes, 0, length);
            pos += length;
            return bytes;
        }

        String string() throws IOException {
            int length = varInt();
            if (length == 0) {
                return "";
            }
            if (length < 0 || length > MAX_STRING_BYTES || length > remaining()) {
                throw new IOException("Bad string length: " + length);
            }
            String value = new String(data, pos, length, StandardCharsets.UTF_8);
            pos += length;
            return value;
        }
    }

    // ==================== 小工具 ====================

    private static JsonObject asObject(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static String str(JsonObject obj, String key, String fallback) {
        return obj.has(key) ? valueAsString(obj.get(key)) : fallback;
    }

    private static String valueAsString(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (element.isJsonPrimitive()) {
            return element.getAsString();
        }
        return element.toString();
    }

    private static boolean bool(JsonObject obj, String key, boolean fallback) {
        if (!obj.has(key)) {
            return fallback;
        }
        JsonElement value = obj.get(key);
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
            return value.getAsBoolean();
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            return value.getAsInt() != 0;
        }
        return fallback;
    }

    private static double number(JsonObject obj, String key, double fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()
                || !obj.get(key).getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        double value = obj.get(key).getAsDouble();
        return Double.isFinite(value) ? value : fallback;
    }

    private static float positiveNumber(JsonObject obj, String key, float fallback) {
        float value = (float) number(obj, key, fallback);
        return value > 0f ? value : fallback;
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0f;
    }

    private static float component(JsonArray array, int index) {
        if (array.size() <= index || !array.get(index).isJsonPrimitive()) {
            return 0f;
        }
        return finite(array.get(index).getAsFloat());
    }

    private static float[] floatArray(JsonObject obj, String key, int size) {
        float[] result = new float[size];
        if (!obj.has(key) || !obj.get(key).isJsonArray()) {
            return result;
        }
        JsonArray array = obj.getAsJsonArray(key);
        for (int i = 0; i < Math.min(array.size(), size); i++) {
            result[i] = finite(array.get(i).getAsFloat());
        }
        return result;
    }

    private static float parseFloatOrSkip(String text) {
        try {
            float value = Float.parseFloat(text);
            return Float.isFinite(value) && value >= 0f ? value : -1f;
        } catch (RuntimeException ignored) {
            return -1f;
        }
    }

    private static String extractFileName(String path) {
        String name = path;
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            name = name.substring(0, dot);
        }
        return name;
    }

    private static String md5Hex(byte[] data) {
        return hex(messageDigest("MD5", data));
    }

    private static String sha256Hex(byte[] data) {
        return hex(messageDigest("SHA-256", data));
    }

    private static byte[] messageDigest(String algorithm, byte[] data) {
        try {
            return MessageDigest.getInstance(algorithm).digest(data);
        } catch (Exception ignored) {
            return EMPTY;
        }
    }

    private static String hex(byte[] digest) {
        StringBuilder builder = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            builder.append(Character.forDigit((b >> 4) & 0xF, 16));
            builder.append(Character.forDigit(b & 0xF, 16));
        }
        return builder.toString();
    }

    private static String folderHash(Map<String, String> md5Map) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("MD5");
        } catch (Exception ignored) {
            return "";
        }
        for (Map.Entry<String, String> entry : md5Map.entrySet()) {
            digest.update(entry.getKey().getBytes(StandardCharsets.UTF_8));
            digest.update(entry.getValue().getBytes(StandardCharsets.UTF_8));
        }
        return hex(digest.digest());
    }

    /** 1=BMP, 2=PNG, 3=JPEG, 4=WEBP, 5=AVIF, 0=未知。 */
    private static int detectFormat(byte[] data) {
        if (data.length >= 2 && data[0] == 'B' && data[1] == 'M') {
            return 1;
        }
        if (data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P'
                && data[2] == 'N' && data[3] == 'G') {
            return 2;
        }
        if (data.length >= 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8) {
            return 3;
        }
        if (data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return 4;
        }
        if (data.length >= 12 && data[4] == 'f' && data[5] == 't' && data[6] == 'y' && data[7] == 'p') {
            return 5;
        }
        return 0;
    }

    /** 图片元数据；坏数据/不支持的编码返回 0 尺寸，由 buildTextures 跳过。 */
    private static ImageMeta parseImageMeta(byte[] data) {
        if (data == null || data.length < 8) {
            return new ImageMeta(0, 0, 0);
        }
        int format = detectFormat(data);
        if (format == 2) {
            if (data.length < 24) {
                return new ImageMeta(0, 0, 2);
            }
            int width = bigEndianInt(data, 16);
            int height = bigEndianInt(data, 20);
            return width > 0 && height > 0 && width <= 16384 && height <= 16384
                    ? new ImageMeta(width, height, 2) : new ImageMeta(0, 0, 2);
        }
        try {
            if (format == 1 || format == 3) {
                BufferedImage image = ImageIO.read(new ByteArrayInputStream(data));
                if (image != null) {
                    return new ImageMeta(image.getWidth(), image.getHeight(), format);
                }
            }
            // WEBP/AVIF/未知编码：不移植解码器，返回 0 尺寸。
            return new ImageMeta(0, 0, format);
        } catch (IOException | RuntimeException ignored) {
            return new ImageMeta(0, 0, format);
        }
    }

    private static int bigEndianInt(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24) | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8) | (data[offset + 3] & 0xFF);
    }

    private record ImageMeta(int width, int height, int format) {
    }

    static int animTypeFromKey(String key) {
        return switch (key) {
            case "main" -> 1;
            case "arm" -> 2;
            case "extra" -> 3;
            case "tac" -> 4;
            case "arrow" -> 5;
            case "carryon" -> 6;
            case "parcool" -> 7;
            case "swem" -> 8;
            case "slashblade" -> 9;
            case "tlm" -> 10;
            case "fp_arm" -> 11;
            case "immersive_melodies" -> 12;
            case "irons_spell_books" -> 13;
            default -> 0;
        };
    }

    static String animKeyFromType(int type) {
        return switch (type) {
            case 1 -> "main";
            case 2 -> "arm";
            case 3 -> "extra";
            case 4 -> "tac";
            case 5 -> "arrow";
            case 6 -> "carryon";
            case 7 -> "parcool";
            case 8 -> "swem";
            case 9 -> "slashblade";
            case 10 -> "tlm";
            case 11 -> "fp_arm";
            case 12 -> "immersive_melodies";
            case 13 -> "irons_spell_books";
            default -> "unknown";
        };
    }
}
