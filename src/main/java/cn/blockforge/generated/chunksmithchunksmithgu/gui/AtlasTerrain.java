package cn.blockforge.generated.chunksmithchunksmithgu.gui;

import cn.blockforge.generated.chunksmithchunksmithgu.ChunkSmithGuiMod;
import cn.blockforge.generated.chunksmithchunksmithgu.net.Net;
import com.mojang.blaze3d.platform.NativeImage;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** 地形快照只在界面打开时分批采样；渲染只读快照，不访问区块。 */
final class AtlasTerrain {
    static final int WIDTH = 112, HEIGHT = 68;
    static final int STEP = 2; // 每隔两个方块取一个地表颜色样本
    private static final int COLS = WIDTH / STEP, ROWS = HEIGHT / STEP;
    private static final int TILE = 16 / STEP;
    private static final int BUDGET = 3;
    private static final int NO_SAMPLE = -1;
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(ChunkSmithGuiMod.MOD_ID, "atlas_terrain_live");

    private final Long2ObjectOpenHashMap<Tile> tiles = new Long2ObjectOpenHashMap<>();
    private final List<Tile> queue = new ArrayList<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final int[] rgbScratch = new int[TILE * TILE];
    private final int[] heightScratch = new int[TILE * TILE];
    private ClientLevel level;
    private final int[] savedPixels = new int[COLS * ROWS];
    private int tick, cursor, left, top, scale = 1, minCX, minCZ, maxCX, maxCZ;
    private boolean dirty, coverageDirty;
    private Net.AtlasCoverage coverage;
    private DynamicTexture texture;

    private static final class Tile {
        final int x, z;
        final int[] rgb = new int[TILE * TILE];
        final int[] height = new int[TILE * TILE];
        int nextTick;
        boolean loaded;

        Tile(int x, int z) {
            this.x = x;
            this.z = z;
        }
    }

    int left() { return left; }
    int top() { return top; }
    boolean ready(ClientLevel current) { return current != null && level == current; }
    int scale() { return scale; }

    void tick(ClientLevel current, int playerX, int playerZ, int centerX, int centerZ, int zoom, Net.AtlasCoverage saved) {
        if (coverage != saved || scale != zoom) dirty = coverageDirty = true;
        coverage = saved;
        scale = zoom;
        if (current != level) {
            level = current;
            tiles.clear();
            queue.clear();
            tick = 0;
            dirty = true;
        }
        if (current == null) return;
        tick++;
        int step = STEP * scale;
        int x0 = Math.floorDiv(centerX, step) * step - WIDTH * scale / 2;
        int z0 = Math.floorDiv(centerZ, step) * step - HEIGHT * scale / 2;
        if (x0 != left || z0 != top) dirty = coverageDirty = true;
        left = x0;
        top = z0;
        // 西、北各保留一格邻居，用于跨区块的坡度阴影。
        int cx = playerX >> 4, cz = playerZ >> 4;
        int x1 = Math.max(cx - 8, (left - step) >> 4), z1 = Math.max(cz - 8, (top - step) >> 4);
        int x2 = Math.min(cx + 8, (left + WIDTH * scale - 1) >> 4), z2 = Math.min(cz + 8, (top + HEIGHT * scale - 1) >> 4);
        if (x1 != minCX || z1 != minCZ || x2 != maxCX || z2 != maxCZ || queue.isEmpty() && x1 <= x2 && z1 <= z2) {
            minCX = x1;
            minCZ = z1;
            maxCX = x2;
            maxCZ = z2;
            if (tiles.values().removeIf(t -> t.x < x1 || t.x > x2 || t.z < z1 || t.z > z2)) dirty = true;
            queue.clear();
            for (int z = z1; z <= z2; z++) {
                for (int x = x1; x <= x2; x++) {
                    long key = ChunkPos.asLong(x, z);
                    Tile tile = tiles.get(key);
                    if (tile == null) {
                        tile = new Tile(x, z);
                        tiles.put(key, tile);
                    }
                    queue.add(tile);
                }
            }
            queue.sort(Comparator.comparingInt(t -> Math.abs(t.x - cx) + Math.abs(t.z - cz)));
            cursor = 0;
        }

        // 不请求区块，也不把区块引用留在缓存里。轮流采样，避免近处图块把远处饿死。
        int budget = BUDGET, size = queue.size();
        for (int checked = 0; checked < size && budget > 0; checked++) {
            Tile tile = queue.get(cursor);
            cursor = (cursor + 1) % size;
            if (tick - tile.nextTick < 0) continue;
            LevelChunk chunk = current.getChunkSource().getChunk(tile.x, tile.z, ChunkStatus.FULL, false);
            if (chunk == null) {
                if (tile.loaded) {
                    tile.loaded = false;
                    tile.nextTick = 0;
                    dirty = true;
                }
                continue;
            }
            budget--;
            sample(current, chunk, tile);
            tile.nextTick = tick + 30;
        }
    }

    private void sample(ClientLevel current, LevelChunk chunk, Tile tile) {
        for (int z = 0; z < TILE; z++) {
            for (int x = 0; x < TILE; x++) {
                int i = z * TILE + x;
                int localX = x * STEP + STEP / 2, localZ = z * STEP + STEP / 2;
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ);
                rgbScratch[i] = NO_SAMPLE;
                heightScratch[i] = current.getMinBuildHeight();
                // 跳过没有地图颜色的表层方块，向下查找的深度也有上限。
                for (int depth = 0; depth < 6 && y - depth >= current.getMinBuildHeight(); depth++) {
                    pos.set((tile.x << 4) + localX, y - depth, (tile.z << 4) + localZ);
                    MapColor color = chunk.getBlockState(pos).getMapColor(current, pos);
                    if (color == MapColor.NONE) continue;
                    if (color == MapColor.SNOW || color == MapColor.ICE || color == MapColor.WATER
                            || color == MapColor.GRASS || color == MapColor.PLANT || color == MapColor.STONE) {
                        var biome = current.getBiome(pos).value();
                        if (color == MapColor.SNOW) rgbScratch[i] = biome.coldEnoughToSnow(pos) ? 0xD9F2FF : 0xF2F1E6;
                        else if (color == MapColor.ICE) rgbScratch[i] = 0x72B8DF;
                        else if (color == MapColor.WATER) rgbScratch[i] = mix(biome.getWaterColor(), 0x317AAB, 55);
                        else if (color == MapColor.GRASS) rgbScratch[i] = mix(biome.getGrassColor(pos.getX(), pos.getZ()), 0x86A65C, 28);
                        else if (color == MapColor.PLANT) rgbScratch[i] = mix(biome.getFoliageColor(), 0x277755, 50);
                        else rgbScratch[i] = biome.coldEnoughToSnow(pos) ? 0x8395AF : color.col;
                    } else rgbScratch[i] = color.col;
                    heightScratch[i] = y - depth;
                    break;
                }
            }
        }
        if (!tile.loaded || !Arrays.equals(tile.rgb, rgbScratch) || !Arrays.equals(tile.height, heightScratch)) {
            System.arraycopy(rgbScratch, 0, tile.rgb, 0, rgbScratch.length);
            System.arraycopy(heightScratch, 0, tile.height, 0, heightScratch.length);
            tile.loaded = true;
            dirty = true;
        }
    }

    void draw(GuiGraphics g, int x, int y) {
        if (dirty) {
            boolean fresh = texture == null;
            if (fresh) {
                texture = new DynamicTexture(COLS, ROWS, false);
                Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
            }
            NativeImage image = texture.getPixels();
            boolean changed = fresh;
            int step = STEP * scale;
            for (int row = 0; row < ROWS; row++) {
                for (int col = 0; col < COLS; col++) {
                    int worldX = left + col * step + step / 2, worldZ = top + row * step + step / 2;
                    int pixelIndex = row * COLS + col;
                    if (coverageDirty) savedPixels[pixelIndex] = coveragePercent(worldX - step / 2, worldZ - step / 2, step);
                    int saved = savedPixels[pixelIndex];
                    Tile tile = tileAt(worldX, worldZ);
                    int index = index(worldX, worldZ);
                    int rgb = tile == null ? NO_SAMPLE : tile.rgb[index];
                    int pixel;
                    if (rgb == NO_SAMPLE) {
                        boolean checker = ((col ^ row) & 1) == 0;
                        int paper = checker ? 0xD5D5C2 : 0xDDDDCC;
                        int tint = saved == 0 ? paper : mix(paper, checker ? 0x4B9E8A : 0x58AB91, 36 + saved * 64 / 100);
                        pixel = shadedAbgr(tint, 255);
                    } else {
                        int h = tile.height[index];
                        int slope = 2 * h - heightAt(worldX, worldZ - STEP, h) - heightAt(worldX - STEP, worldZ, h);
                        // 存档图层在实景上只加轻微色调，别把积雪、冰面和树林盖成同一种绿。
                        if (saved > 0) rgb = mix(rgb, 0x1B9D85, 4 + saved * 17 / 100);
                        pixel = shadedAbgr(rgb, 242 + Math.max(-42, Math.min(13, slope * 6)));
                    }
                    if (fresh || image.getPixelRGBA(col, row) != pixel) {
                        image.setPixelRGBA(col, row, pixel);
                        changed = true;
                    }
                }
            }
            if (changed) texture.upload();
            dirty = coverageDirty = false;
        }
        if (texture != null) {
            g.blit(TEXTURE, x, y, WIDTH, HEIGHT, 0F, 0F, COLS, ROWS, COLS, ROWS);
        }
    }

    private int coveragePercent(int x, int z, int step) {
        if (coverage == null) return 0;
        int x0 = x >> 4, z0 = z >> 4, x1 = (x + step - 1) >> 4, z1 = (z + step - 1) >> 4;
        int saved = 0;
        for (int cz = z0; cz <= z1; cz++) {
            for (int cx = x0; cx <= x1; cx++) if (coverage.saved(cx, cz)) saved++;
        }
        return 100 * saved / ((x1 - x0 + 1) * (z1 - z0 + 1));
    }

    private static int mix(int a, int b, int percent) {
        int n = 100 - percent;
        int r = ((a >> 16 & 255) * n + (b >> 16 & 255) * percent) / 100;
        int g = ((a >> 8 & 255) * n + (b >> 8 & 255) * percent) / 100;
        int bl = ((a & 255) * n + (b & 255) * percent) / 100;
        return r << 16 | g << 8 | bl;
    }

    private Tile tileAt(int x, int z) {
        Tile tile = tiles.get(ChunkPos.asLong(x >> 4, z >> 4));
        return tile != null && tile.loaded ? tile : null;
    }

    private int heightAt(int x, int z, int fallback) {
        Tile tile = tileAt(x, z);
        int i = index(x, z);
        return tile == null || tile.rgb[i] == NO_SAMPLE ? fallback : tile.height[i];
    }

    private static int index(int x, int z) {
        return ((z & 15) / STEP) * TILE + (x & 15) / STEP;
    }

    private static int shadedAbgr(int rgb, int light) {
        int r = ((rgb >>> 16) & 255) * light / 255;
        int g = ((rgb >>> 8) & 255) * light / 255;
        int b = (rgb & 255) * light / 255;
        return 0xFF000000 | b << 16 | g << 8 | r;
    }

    void close() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(TEXTURE);
            texture = null;
        }
        tiles.clear();
        queue.clear();
        level = null;
        coverage = null;
    }
}
