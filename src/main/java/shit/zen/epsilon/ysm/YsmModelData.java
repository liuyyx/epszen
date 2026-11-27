package shit.zen.epsilon.ysm;

import org.joml.Vector2f;
import org.joml.Vector3f;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * YSM 的轻量网格数据，移植自源 {@code com.github.epsilon.ysm.model.YsmModelData}
 * （源实现来自 YSMClientMapper.buildMesh，去掉了 geckolib 依赖）。
 *
 * <p>骨骼 pivot 保留源文件的“像素”值（渲染方负责 ÷16），rotation 为弧度，
 * quad 顶点已经是方块单位。纹理统一输出为 PNG 字节。</p>
 */
public class YsmModelData {
    public final List<Bone> bones = new ArrayList<>();
    /** 骨骼名 -&gt; 索引（渲染时快速回填父级姿态）。 */
    public final Map<String, Integer> boneIndex = new HashMap<>();
    /** 纹理名 -&gt; PNG 字节。 */
    public final Map<String, byte[]> textures = new LinkedHashMap<>();

    public static final class Bone {
        public String name;
        public float pivotX, pivotY, pivotZ;
        public float rotX, rotY, rotZ;
        public int parentIndex = -1;
        public boolean glow;
        public final List<Cube> cubes = new ArrayList<>();
    }

    public static final class Cube {
        public final List<Quad> quads = new ArrayList<>();
    }

    public static final class Quad {
        public final Vector3f normal = new Vector3f();
        public final Vector3f[] positions = new Vector3f[4];
        public final Vector2f[] uvs = new Vector2f[4];
    }

    /**
     * 从 RawYsmModel 构建主模型（骨骼 + 四边形 + 主纹理）。镜像/负体积 cube
     * 会保留在网格中，由渲染方处理绕序；丢弃它们会让合法模型部件消失。
     */
    public static YsmModelData buildModel(RawYsmModel raw) {
        YsmModelData model = new YsmModelData();
        if (raw == null || raw.mainEntity == null) {
            return model;
        }
        buildMesh(model, raw.mainEntity.mainModel);
        buildTextures(model, raw.mainEntity.textures);
        return model;
    }

    /**
     * 构建第一人称手模。armModel 使用独立骨骼树，不能复用 mainModel 的
     * parentIndex；纹理与主模型共享同一份 PNG 字节，方便渲染方只绑定一次。
     */
    public static YsmModelData buildArmModel(RawYsmModel raw) {
        YsmModelData model = new YsmModelData();
        if (raw == null || raw.mainEntity == null) {
            return model;
        }
        buildMesh(model, raw.mainEntity.armModel);
        buildTextures(model, raw.mainEntity.textures);
        return model;
    }

    /** 仅烘焙一段几何，不复制纹理（源码 YsmModelData.buildGeometry 的等价实现）。 */
    public static YsmModelData buildGeometry(RawYsmModel.RawGeometry rawGeo) {
        YsmModelData model = new YsmModelData();
        buildMesh(model, rawGeo);
        return model;
    }

    private static void buildMesh(YsmModelData model, RawYsmModel.RawGeometry rawGeo) {
        if (rawGeo == null || rawGeo.bones == null) {
            return;
        }
        List<String> parentNames = new ArrayList<>(rawGeo.bones.size());
        for (RawYsmModel.RawBone rb : rawGeo.bones) {
            if (rb == null) {
                parentNames.add(null);
                continue;
            }
            Bone bone = new Bone();
            bone.name = rb.name;
            bone.glow = rb.name != null && rb.name.startsWith("ysmGlow");
            bone.pivotX = finiteOrZero(rb.pivot, 0);
            bone.pivotY = finiteOrZero(rb.pivot, 1);
            bone.pivotZ = finiteOrZero(rb.pivot, 2);
            bone.rotX = finiteOrZero(rb.rotation, 0);
            bone.rotY = finiteOrZero(rb.rotation, 1);
            bone.rotZ = finiteOrZero(rb.rotation, 2);
            parentNames.add(rb.parentName);

            if (rb.cubes != null) {
                for (RawYsmModel.RawCube rc : rb.cubes) {
                    if (rc == null || rc.faces == null) {
                        continue;
                    }
                    Cube cube = new Cube();
                    for (RawYsmModel.RawFace rf : rc.faces) {
                        if (!isValidFace(rf)) {
                            continue;
                        }
                        Quad quad = new Quad();
                        quad.normal.set(rf.normal[0], rf.normal[1], rf.normal[2]);
                        for (int i = 0; i < 4; i++) {
                            quad.positions[i] = new Vector3f(rf.positions[i][0], rf.positions[i][1], rf.positions[i][2]);
                            quad.uvs[i] = new Vector2f(rf.u[i], rf.v[i]);
                        }
                        cube.quads.add(quad);
                    }
                    bone.cubes.add(cube);
                }
            }
            if (bone.name != null) {
                model.boneIndex.put(bone.name, model.bones.size());
            }
            model.bones.add(bone);
        }

        // 父名回填；悬空/空父名保持 -1。
        for (int i = 0; i < model.bones.size(); i++) {
            String parentName = parentNames.get(i);
            if (parentName == null || parentName.isEmpty()) {
                continue;
            }
            Integer parent = model.boneIndex.get(parentName);
            if (parent != null) {
                model.bones.get(i).parentIndex = parent;
            }
        }
    }

    /** NaN / Infinity / 越界下标一律归零，不把非法变换传给渲染层。 */
    private static float finiteOrZero(float[] values, int index) {
        if (values == null || index < 0 || index >= values.length) {
            return 0f;
        }
        float value = values[index];
        return Float.isFinite(value) ? value : 0f;
    }

    /** 顶点/UV/法线必须齐全且有限；退化或 NaN 面直接跳过。 */
    private static boolean isValidFace(RawYsmModel.RawFace face) {
        if (face == null || face.normal == null || face.normal.length < 3
                || face.positions == null || face.positions.length < 4
                || face.u == null || face.u.length < 4 || face.v == null || face.v.length < 4) {
            return false;
        }
        for (float component : face.normal) {
            if (!Float.isFinite(component)) {
                return false;
            }
        }
        for (int i = 0; i < 4; i++) {
            if (face.positions[i] == null || face.positions[i].length < 3) {
                return false;
            }
            for (int j = 0; j < 3; j++) {
                if (!Float.isFinite(face.positions[i][j])) {
                    return false;
                }
            }
            if (!Float.isFinite(face.u[i]) || !Float.isFinite(face.v[i])) {
                return false;
            }
        }
        return true;
    }

    private static void buildTextures(YsmModelData model, Map<String, RawYsmModel.RawTexture> source) {
        if (source == null) {
            return;
        }
        for (Map.Entry<String, RawYsmModel.RawTexture> entry : source.entrySet()) {
            RawYsmModel.RawTexture rawTex = entry.getValue();
            if (rawTex == null) {
                continue;
            }
            byte[] png = toPng(rawTex.data, rawTex.imageFormat, rawTex.width, rawTex.height);
            if (png != null && png.length > 0) {
                model.textures.put(entry.getKey(), png);
            }
        }
    }

    /**
     * imageFormat 2：PNG 原样返回（保留文件字节）；-1：RGBA 原始数据转 PNG；
     * 0/1/3：ImageIO 解码后重编码 PNG；4/5（WebP/AVIF）与其他未知格式返回 null
     * ——当前数据层只接受 PNG，且不移植源项目的 zstd/avif/webp 解码器。
     *
     * <p>宽高必须为正、有上界，像素数与字节数用 long 计算：width*height*4 的
     * int 溢出会绕过校验，随后 new BufferedImage(65536,65536) 直接 OOM。</p>
     */
    private static byte[] toPng(byte[] data, int imageFormat, int width, int height) {
        if (data == null || data.length == 0) {
            return null;
        }
        if (imageFormat == 2) {
            if (!isPng(data)) {
                return null;
            }
            // IHDR 存在时顺带校验宽高；短文件仍按源实现原样保留。
            if (data.length >= 24) {
                int w = readIntBE(data, 16);
                int h = readIntBE(data, 20);
                if (w <= 0 || h <= 0 || w > 16384 || h > 16384) {
                    return null;
                }
            }
            return data;
        }
        try {
            BufferedImage img;
            if (imageFormat == -1) {
                long pixelCount = (long) width * (long) height;
                if (width <= 0 || height <= 0 || width > 8192 || height > 8192
                        || pixelCount <= 0 || pixelCount > 64L * 1024L * 1024L
                        || data.length < pixelCount * 4L) {
                    return null;
                }
                img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                int[] pixels = new int[(int) pixelCount];
                for (int i = 0; i < pixels.length; i++) {
                    int r = data[i * 4] & 0xFF;
                    int g = data[i * 4 + 1] & 0xFF;
                    int b = data[i * 4 + 2] & 0xFF;
                    int a = data[i * 4 + 3] & 0xFF;
                    pixels[i] = (a << 24) | (r << 16) | (g << 8) | b;
                }
                img.setRGB(0, 0, width, height, pixels, 0, width);
            } else if (imageFormat == 0 || imageFormat == 1 || imageFormat == 3) {
                img = ImageIO.read(new ByteArrayInputStream(data));
            } else {
                // WebP/AVIF 及未知编码：不假实现解码。
                return null;
            }
            if (img == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(img, "png", out)) {
                return null;
            }
            return out.toByteArray();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean isPng(byte[] data) {
        return data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P'
                && data[2] == 'N' && data[3] == 'G'
                && data[4] == 0x0D && data[5] == 0x0A && data[6] == 0x1A && data[7] == 0x0A;
    }

    private static int readIntBE(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24) | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8) | (data[offset + 3] & 0xFF);
    }
}
