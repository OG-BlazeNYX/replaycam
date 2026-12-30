package dev.blazenyx.replaycam;

import dev.blazenyx.replaycam.core.CameraPath;
import dev.blazenyx.replaycam.core.Pose;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;

public final class Exporter {
    private static List<Pose> keys;
    private static CameraPath.Style style;
    private static Marker camera;
    private static ClientLevel level;
    private static Path dir;
    private static int frame, total, fps, oldChunks;
    private static boolean oldHideGui;
    private static long readyAt;
    private static volatile boolean busy;

    private Exporter() {}

    public static boolean running() {
        return keys != null;
    }

    public static void start(List<Pose> path, CameraPath.Style s, int targetFps, int chunks) {
        Minecraft mc = Minecraft.getInstance();
        if (running() || busy || mc.level == null || path.size() < 2) return;
        dir = FabricLoader.getInstance().getGameDir().resolve("replaycam").resolve("frames-" + System.currentTimeMillis());
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            e.printStackTrace();
            return;
        }
        keys = List.copyOf(path);
        style = s;
        fps = targetFps;
        frame = 0;
        total = CameraPath.frameCount(keys.get(keys.size() - 1).tick(), fps);
        level = mc.level;
        camera = new Marker(EntityType.MARKER, level);
        oldChunks = mc.options.renderDistance().get();
        oldHideGui = mc.options.hideGui;
        mc.options.renderDistance().set(chunks);
        mc.options.hideGui = true;
        readyAt = System.currentTimeMillis() + 8000;
        move(mc);
        mc.setCameraEntity(camera);
    }

    public static void stop() {
        if (!running()) return;
        Minecraft mc = Minecraft.getInstance();
        keys = null;
        mc.options.renderDistance().set(oldChunks);
        mc.options.hideGui = oldHideGui;
        if (mc.player != null) {
            mc.setCameraEntity(mc.player);
            mc.player.displayClientMessage(Component.literal("Exported " + frame + " of " + total + " frames"), false);
        }
    }

    private static void move(Minecraft mc) {
        Pose p = CameraPath.sample(keys, CameraPath.frameTick(frame, fps), style);
        camera.snapTo(p.x(), p.y(), p.z(), p.yaw(), p.pitch());
        camera.setOldPosAndRot();
    }

    public static void beforeFrame() {
        if (!running()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            stop();
            return;
        }
        move(mc);
    }

    public static void afterFrame() {
        Minecraft mc = Minecraft.getInstance();
        if (!running() || busy || mc.screen != null || System.currentTimeMillis() < readyAt) return;
        busy = true;
        Path file = dir.resolve(String.format("%06d.png", frame));
        Screenshot.takeScreenshot(mc.getMainRenderTarget(), image -> CompletableFuture.runAsync(() -> {
            try (image) {
                image.writeToFile(file);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }).whenComplete((v, e) -> mc.execute(() -> {
            busy = false;
            if (running() && ++frame >= total) stop();
        })));
    }
}
