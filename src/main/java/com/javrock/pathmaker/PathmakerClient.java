package com.javrock.pathmaker;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class PathmakerClient implements ClientModInitializer {
    private static KeyBinding addNodeKey;
    private static KeyBinding undoNodeKey;
    private static KeyBinding clearKey;
    private static KeyBinding toggleHologramKey;
    private static KeyBinding cycleWidthKey;

    private final List<BlockPos> nodes = new ArrayList<>();
    private final Set<BlockPos> pathBlocks = new HashSet<>();
    private boolean showHologram = true;
    private int roadWidth = 3; // 3, 5, 7

    @Override
    public void onInitializeClient() {
        addNodeKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pathmaker.add_node", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.categories.pathmaker"));
        undoNodeKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pathmaker.undo_node", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_U, "key.categories.pathmaker"));
        clearKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pathmaker.clear", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.pathmaker"));
        toggleHologramKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pathmaker.toggle_hologram", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, "key.categories.pathmaker"));
        cycleWidthKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pathmaker.cycle_width", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "key.categories.pathmaker"));

        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        WorldRenderEvents.AFTER_TRANSLUCENT.register(this::onWorldRender);
    }

    private void onClientTick(MinecraftClient client) {
        if (client.player == null || client.world == null) return;

        while (addNodeKey.wasPressed()) {
            HitResult hit = client.crosshairTarget;
            BlockPos pos;
            if (hit != null && hit.getType() == HitResult.Type.BLOCK) {
                pos = ((BlockHitResult) hit).getBlockPos();
            } else {
                pos = client.player.getBlockPos().down();
            }
            nodes.add(pos);
            recalculatePath();
            client.player.sendMessage(Text.literal("§b[Pathmaker] §fTitik #" + nodes.size() + " ditambahkan: §a" + pos.toShortString() + " §7(" + pathBlocks.size() + " blok)"), true);
        }

        while (undoNodeKey.wasPressed()) {
            if (!nodes.isEmpty()) {
                nodes.remove(nodes.size() - 1);
                recalculatePath();
                client.player.sendMessage(Text.literal("§b[Pathmaker] §eTitik terakhir dihapus. Sisa: " + nodes.size()), true);
            }
        }

        while (clearKey.wasPressed()) {
            nodes.clear();
            pathBlocks.clear();
            client.player.sendMessage(Text.literal("§b[Pathmaker] §cSemua titik & hologram dihapus."), true);
        }

        while (toggleHologramKey.wasPressed()) {
            showHologram = !showHologram;
            client.player.sendMessage(Text.literal("§b[Pathmaker] Hologram: " + (showHologram ? "§aAKTIF" : "§cNONAKTIF")), true);
        }

        while (cycleWidthKey.wasPressed()) {
            roadWidth = (roadWidth == 3) ? 5 : (roadWidth == 5 ? 7 : 3);
            recalculatePath();
            client.player.sendMessage(Text.literal("§b[Pathmaker] §fLebar jalan: §e" + roadWidth + " blok"), true);
        }
    }

    private void recalculatePath() {
        pathBlocks.clear();
        if (nodes.size() < 2) return;

        int half = roadWidth / 2;
        for (int i = 0; i < nodes.size() - 1; i++) {
            BlockPos a = nodes.get(i);
            BlockPos b = nodes.get(i + 1);

            double dist = Math.sqrt(a.getSquaredDistance(b));
            int steps = Math.max(1, (int) Math.ceil(dist * 2.5));

            double dx = b.getX() - a.getX();
            double dz = b.getZ() - a.getZ();
            double len = Math.max(0.001, Math.hypot(dx, dz));
            double px = -dz / len;
            double pz = dx / len;

            for (int s = 0; s <= steps; s++) {
                double t = (double) s / steps;
                double cx = a.getX() + dx * t;
                double cy = a.getY() + (b.getY() - a.getY()) * t;
                double cz = a.getZ() + dz * t;

                for (int w = -half; w <= half; w++) {
                    int bx = (int) Math.round(cx + px * w);
                    int by = (int) Math.round(cy);
                    int bz = (int) Math.round(cz + pz * w);
                    pathBlocks.add(new BlockPos(bx, by, bz));
                }
            }
        }
    }

    private void onWorldRender(WorldRenderContext context) {
        if (!showHologram || (nodes.isEmpty() && pathBlocks.isEmpty())) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) return;

        Vec3d cam = context.camera().getPos();
        MatrixStack matrices = context.matrixStack();
        if (matrices == null) return;

        matrices.push();
        matrices.translate(-cam.x, -cam.y, -cam.z);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        Matrix4f mat = matrices.peek().getPositionMatrix();

        // Render Path Blocks (Blue = place block, Yellow = flatten/shovel, Red = dig above)
        for (BlockPos pos : pathBlocks) {
            BlockState state = client.world.getBlockState(pos);
            BlockState above = client.world.getBlockState(pos.up());

            if (!above.isAir() && !above.isReplaceable()) {
                // Red: dig block above
                drawBoxTop(buffer, mat, pos.up(), 1.0f, 0.15f, 0.15f, 0.50f);
            } else if (state.isAir() || state.isReplaceable()) {
                // Blue: place block
                drawBoxTop(buffer, mat, pos, 0.08f, 0.62f, 1.0f, 0.48f);
            } else {
                // Yellow: solid block, flatten/path
                drawBoxTop(buffer, mat, pos, 1.0f, 0.85f, 0.12f, 0.36f);
            }
        }

        // Render Nodes (Bright Green markers)
        for (BlockPos node : nodes) {
            drawBoxTop(buffer, mat, node, 0.1f, 1.0f, 0.35f, 0.80f);
        }

        BufferRenderer.drawWithGlobalProgram(buffer.end());

        // Render Center Guide Lines
        if (nodes.size() >= 2) {
            BufferBuilder lineBuf = tessellator.begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
            for (int i = 0; i < nodes.size() - 1; i++) {
                BlockPos a = nodes.get(i);
                BlockPos b = nodes.get(i + 1);
                lineBuf.vertex(mat, a.getX() + 0.5f, a.getY() + 1.18f, a.getZ() + 0.5f).color(0.0f, 1.0f, 1.0f, 1.0f);
                lineBuf.vertex(mat, b.getX() + 0.5f, b.getY() + 1.18f, b.getZ() + 0.5f).color(0.0f, 1.0f, 1.0f, 1.0f);
            }
            BufferRenderer.drawWithGlobalProgram(lineBuf.end());
        }

        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        matrices.pop();
    }

    private void drawBoxTop(BufferBuilder buffer, Matrix4f mat, BlockPos pos, float r, float g, float b, float a) {
        float x1 = pos.getX() + 0.04f;
        float z1 = pos.getZ() + 0.04f;
        float x2 = pos.getX() + 0.96f;
        float z2 = pos.getZ() + 0.96f;
        float y = pos.getY() + 1.025f;

        buffer.vertex(mat, x1, y, z1).color(r, g, b, a);
        buffer.vertex(mat, x1, y, z2).color(r, g, b, a);
        buffer.vertex(mat, x2, y, z2).color(r, g, b, a);
        buffer.vertex(mat, x2, y, z1).color(r, g, b, a);
    }
}
