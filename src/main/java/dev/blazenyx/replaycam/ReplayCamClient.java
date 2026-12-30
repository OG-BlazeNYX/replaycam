package dev.blazenyx.replaycam;

import dev.blazenyx.replaycam.core.CameraPath;
import dev.blazenyx.replaycam.core.Pose;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;

public final class ReplayCamClient implements ClientModInitializer {
    private List<Pose> poses;
    private List<Pose> last = List.of();
    private final List<Pose> points = new ArrayList<>();
    private int fps = 120;
    private int chunks = 32;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            var p = client.player;
            if (poses == null || p == null || client.isPaused()) return;
            poses.add(new Pose(poses.size(), p.getX(), p.getEyeY(), p.getZ(), p.getYRot(), p.getXRot()));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            Exporter.stop();
            save();
            points.clear();
            last = List.of();
        });
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof PauseScreen pause) || !pause.showsPauseMenu() || client.player == null) return;
            var buttons = Screens.getButtons(screen);
            if (Exporter.running()) {
                buttons.add(button(0, "Stop Export", b -> Exporter.stop()));
                return;
            }
            buttons.add(button(0, poses == null ? "Start Recording" : "Stop Recording", b -> {
                if (poses == null) poses = new ArrayList<>();
                else save();
                b.setMessage(Component.literal(poses == null ? "Start Recording" : "Stop Recording"));
            }));
            buttons.add(button(1, "Export Recording", b -> export(client, last, CameraPath.Style.SMOOTH_GLIDE)));
            buttons.add(button(2, "Add Point (" + points.size() + ")", b -> {
                var p = client.player;
                points.add(new Pose(0, p.getX(), p.getEyeY(), p.getZ(), p.getYRot(), p.getXRot()));
                b.setMessage(Component.literal("Add Point (" + points.size() + ")"));
            }));
            buttons.add(button(3, "Smooth Glide", b -> export(client, timed(60), CameraPath.Style.SMOOTH_GLIDE)));
            buttons.add(button(4, "Quick Movement", b -> export(client, timed(16), CameraPath.Style.QUICK_MOVEMENT)));
            buttons.add(button(5, "Clear Points", b -> points.clear()));
            buttons.add(button(6, "FPS: " + fps, b -> {
                fps = fps == 40 ? 60 : fps == 60 ? 120 : 40;
                b.setMessage(Component.literal("FPS: " + fps));
            }));
            buttons.add(button(7, "Chunks: " + chunks, b -> {
                chunks = chunks >= 32 ? 8 : chunks + 8;
                b.setMessage(Component.literal("Chunks: " + chunks));
            }));
        });
    }

    private static Button button(int row, String label, Button.OnPress action) {
        return Button.builder(Component.literal(label), action).bounds(4, 4 + row * 22, 96, 20).build();
    }

    private List<Pose> timed(int gap) {
        List<Pose> out = new ArrayList<>();
        for (Pose p : points) out.add(new Pose(out.size() * gap, p.x(), p.y(), p.z(), p.yaw(), p.pitch()));
        return out;
    }

    private void export(Minecraft client, List<Pose> path, CameraPath.Style style) {
        if (path.size() < 2) {
            client.player.displayClientMessage(Component.literal("Need a finished recording or 2 camera points"), false);
            return;
        }
        client.setScreen(null);
        Exporter.start(path, style, fps, chunks);
    }

    private void save() {
        List<Pose> done = poses;
        poses = null;
        if (done == null || done.isEmpty()) return;
        last = done;
        Path dir = FabricLoader.getInstance().getGameDir().resolve("replaycam");
        Path file = dir.resolve("rec-" + System.currentTimeMillis() + ".csv");
        new Thread(() -> {
            try {
                Files.createDirectories(dir);
                try (BufferedWriter w = Files.newBufferedWriter(file)) {
                    for (Pose p : done) {
                        w.write(p.tick() + "," + p.x() + "," + p.y() + "," + p.z() + "," + p.yaw() + "," + p.pitch());
                        w.newLine();
                    }
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }, "replaycam-save").start();
    }
}
