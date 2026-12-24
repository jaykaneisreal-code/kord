package com.example.bells;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.*;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.entity.feature.EyesFeatureRenderer;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

public class BellsClient implements ClientModInitializer {
    private static final EntityModelLayer TUTOR = new EntityModelLayer(id("tutor"), "main");
    private static final EntityModelLayer JESUS = new EntityModelLayer(id("jesus"), "main");
    private static final EntityModelLayer MELTED = new EntityModelLayer(id("melted"), "main");
    private static final EntityModelLayer PICTURE = new EntityModelLayer(id("picture"), "main");
    private static final EntityModelLayer TOY = new EntityModelLayer(id("toymaker"), "main");
    private int kind, ticks;
    private int flash, cooldown = 400;

    private static Identifier id(String path) {
        return Identifier.of("whenthebells", path);
    }

    @Override
    public void onInitializeClient() {
        EntityModelLayerRegistry.registerModelLayer(TUTOR, BellsClient::tutor);
        EntityModelLayerRegistry.registerModelLayer(JESUS, BellsClient::jesus);
        EntityModelLayerRegistry.registerModelLayer(MELTED, BellsClient::melted);
        EntityModelLayerRegistry.registerModelLayer(PICTURE, BellsClient::picture);
        EntityRendererRegistry.register(Bells.MELTED, c -> new Custom(c, MELTED, "melted"));
        EntityRendererRegistry.register(Bells.MISSING, c -> new Custom(c, PICTURE, "missing"));
        EntityRendererRegistry.register(Bells.WATCHER, c -> new Custom(c, PICTURE, "watcher"));
        EntityRendererRegistry.register(Bells.MIMIC, MimicRenderer::new);
        EntityRendererRegistry.register(Bells.TUTOR, c -> new Custom(c, TUTOR, "tutor"));
        EntityRendererRegistry.register(Bells.JESUS, c -> new Custom(c, JESUS, "jesus"));
        EntityModelLayerRegistry.registerModelLayer(TOY, BellsClient::toymaker);
        EntityRendererRegistry.register(Bells.TOYMAKER, c -> new Custom(c, TOY, "toymaker"));

        ClientPlayNetworking.registerGlobalReceiver(Screen.ID, (payload, context) -> {
            if (payload.kind() == 5) {
                startFlash(context.client());
                return;
            }
            kind = payload.kind();
            ticks = payload.ticks();
        });
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (ticks > 0) ticks--;
            // A tenth of a second of inverted, upside down world, now and then
            if (flash > 0) {
                if (--flash == 0) client.gameRenderer.disablePostProcessor();
            } else if (client.world != null && !client.isPaused() && --cooldown <= 0 && client.world.random.nextInt(600) == 0) {
                startFlash(client);
            }
            if (client.world != null) client.getMusicTracker().stop(); // no Minecraft music, ever
            if (client.world == null) ticks = 0;
            // In the play place, sneaking makes you crawl
            else if (client.player != null && client.player.isSneaking() && !client.player.isSpectator()
                    && client.world.getRegistryKey().getValue().equals(id("level4"))) {
                client.player.setPose(net.minecraft.entity.EntityPose.SWIMMING);
            }
        });
        HudRenderCallback.EVENT.register((draw, counter) -> {
            if (ticks <= 0) return;
            MinecraftClient client = MinecraftClient.getInstance();
            int w = draw.getScaledWindowWidth(), h = draw.getScaledWindowHeight();
            if (kind == 4) {
                draw.fill(0, 0, w, h, 0xFF000000);
                draw.drawCenteredTextWithShadow(client.textRenderer, "THE END", w / 2, h / 2 - 4, 0xFFFFFF);
                return;
            }
            if (kind == 2) {
                int size = h / 2;
                // TIHO: a face that keeps breaking into static
                String picture = ticks / 6 % 4 == 0 ? "tiho_static" : "tiho";
                draw.drawTexture(id("textures/gui/" + picture + ".png"), (w - size) / 2, (h - size) / 2, 0, 0, size, size, size, size);
                return;
            }
            boolean flash = kind != 3 || ticks / 8 % 2 == 0;
            draw.fill(0, 0, w, h, flash ? 0x99AA0000 : 0x44AA0000);
            draw.getMatrices().push();
            draw.getMatrices().translate(w / 2f, h / 2f, 0);
            draw.getMatrices().scale(5f, 5f, 1f);
            draw.drawCenteredTextWithShadow(client.textRenderer, kind == 1 ? "FEAST" : "RUN", 0, -4, 0xFFFFFF);
            draw.getMatrices().pop();
        });
    }

    private void startFlash(MinecraftClient client) {
        client.gameRenderer.loadPostProcessor(id("shaders/post/flash.json"));
        flash = 2;
        cooldown = 400; // at least 20 seconds apart
    }

    // Tall, thin, armless shadow with a big rounded head
    private static TexturedModelData tutor() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();
        root.addChild("head", ModelPartBuilder.create()
                        .uv(0, 0).cuboid(-7, -14, -6, 14, 14, 12)
                        .uv(0, 64).cuboid(-5, -16, -5, 10, 2, 10)
                        .uv(0, 64).cuboid(-5, 0, -5, 10, 2, 10),
                ModelTransform.of(0, -22, -1, 0.1f, 0, 0.22f));
        root.addChild("body", ModelPartBuilder.create().uv(64, 0).cuboid(-5, 0, -3, 10, 14, 6)
                .uv(64, 24).cuboid(-4, 14, -2.5f, 8, 11, 5), ModelTransform.pivot(0, -22, 0));
        root.addChild("left_leg", ModelPartBuilder.create().uv(96, 40).cuboid(-2, 0, -2, 4, 21, 4), ModelTransform.pivot(2, 3, 0));
        root.addChild("right_leg", ModelPartBuilder.create().uv(96, 40).cuboid(-2, 0, -2, 4, 21, 4), ModelTransform.pivot(-2, 3, 0));
        for (int i = 0; i < 6; i++) { // knobbly spine
            root.addChild("spike" + i, ModelPartBuilder.create().uv(96, 70).cuboid(-1, 0, 0, 2, 2, 4),
                    ModelTransform.of(0, -20 + i * 4, 2, -0.5f, 0, 0));
        }
        return TexturedModelData.of(data, 128, 128);
    }

    // Three legs, a flared skirt-hem body and three faces
    private static TexturedModelData jesus() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();
        for (int i = 0; i < 3; i++) {
            float angle = (float) (i * Math.PI * 2 / 3);
            root.addChild("head" + i, ModelPartBuilder.create().uv(0, 0).cuboid(-5, -10, -9, 10, 10, 10),
                    ModelTransform.of(0, -10, 0, 0, angle, 0));
            root.addChild(i == 0 ? "left_leg" : i == 1 ? "right_leg" : "third_leg",
                    ModelPartBuilder.create().uv(64, 40).cuboid(-2, 0, -2, 4, 18, 4),
                    ModelTransform.pivot((float) Math.sin(angle) * 6, 6, (float) Math.cos(angle) * 6));
        }
        root.addChild("waist", ModelPartBuilder.create().uv(0, 64).cuboid(-5, -10, -5, 10, 6, 10), ModelTransform.NONE);
        root.addChild("skirt", ModelPartBuilder.create().uv(0, 84).cuboid(-8, -4, -8, 16, 6, 16), ModelTransform.NONE);
        root.addChild("hem", ModelPartBuilder.create().uv(0, 106).cuboid(-10, 2, -10, 20, 2, 20), ModelTransform.NONE);
        for (int i = 0; i < 16; i++) { // torn strips hanging off the hem
            float a = (float) (i * Math.PI / 8);
            root.addChild("strip" + i, ModelPartBuilder.create().uv(0, 64).cuboid(-1, 0, 0, 2, 4 + i * 5 % 9, 1),
                    ModelTransform.of((float) Math.sin(a) * 9, 4, (float) Math.cos(a) * 9, 0, a, 0));
        }
        return TexturedModelData.of(data, 128, 128);
    }

    // Slumped, dripping, with its head bent 90 degrees to one side
    private static TexturedModelData melted() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();
        root.addChild("head", ModelPartBuilder.create().uv(0, 0).cuboid(-5, -10, -5, 10, 10, 10),
                ModelTransform.of(1, -6, -1, 0, 0, (float) (Math.PI / 2)));
        root.addChild("body", ModelPartBuilder.create().uv(64, 0).cuboid(-5, -6, -3, 10, 18, 6)
                .cuboid(-7, 8, -4, 5, 8, 8).cuboid(2, 6, -2, 6, 7, 5), ModelTransform.NONE);
        root.addChild("arms", ModelPartBuilder.create().uv(64, 40).cuboid(-9, -5, -2, 4, 24, 4)
                .cuboid(5, -5, -2, 4, 17, 4), ModelTransform.NONE);
        root.addChild("left_leg", ModelPartBuilder.create().uv(64, 40).cuboid(-2, 0, -2, 4, 12, 4), ModelTransform.pivot(2.5f, 12, 0));
        root.addChild("right_leg", ModelPartBuilder.create().uv(64, 40).cuboid(-2, 0, -2, 4, 12, 4), ModelTransform.pivot(-2.5f, 12, 0));
        for (int i = 0; i < 4; i++) { // ribs poking out, and long drips
            root.addChild("rib" + i, ModelPartBuilder.create().uv(100, 100).cuboid(-6, 0, -4, 12, 1, 1),
                    ModelTransform.of(0, -3 + i * 3, 0, 0, 0, 0.1f));
            root.addChild("drip" + i, ModelPartBuilder.create().uv(0, 40).cuboid(0, 0, 0, 1, 7 + i * 2, 1),
                    ModelTransform.pivot(-8 + i * 5, 4, -3));
        }
        root.addChild("puddle", ModelPartBuilder.create().uv(0, 90).cuboid(-9, 22, -9, 18, 2, 18), ModelTransform.NONE);
        return TexturedModelData.of(data, 128, 128);
    }

    // A flat square for floating pictures
    private static TexturedModelData picture() {
        ModelData data = new ModelData();
        data.getRoot().addChild("sheet", ModelPartBuilder.create().uv(0, 0).cuboid(-8, 8, 0, 16, 16, 0), ModelTransform.NONE);
        return TexturedModelData.of(data, 32, 16);
    }

    // Hunched over a curved spine, with a wide-topped, pointed-chin head
    private static TexturedModelData toymaker() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();
        ModelPartData low = root.addChild("spine1", segment(8, 5), ModelTransform.of(0, 13, 2, 0.15f, 0, 0));
        ModelPartData mid = low.addChild("spine2", segment(9, 5), ModelTransform.of(0, -5, 0, 0.45f, 0, 0));
        ModelPartData top = mid.addChild("spine3", segment(12, 5), ModelTransform.of(0, -5, 0, 0.55f, 0, 0));

        int[] widths = {12, 14, 12, 8, 4};
        ModelPartBuilder skull = ModelPartBuilder.create();
        for (int i = 0; i < widths.length; i++) {
            int w = widths[i], y = -9 + i * 2;
            skull.uv(0, 0).cuboid(-w / 2f, y, -5, w, 2, 6);
            // flat plates that carry one continuous face across the rows
            skull.uv(36 + (14 - w) / 2, i * 2).cuboid(-w / 2f, y, -5.05f, w, 2, 0);
        }
        top.addChild("head", skull, ModelTransform.of(0, -5, -1, -1.15f, 0, 0));

        for (int side : new int[]{-1, 1}) {
            String name = side < 0 ? "right" : "left";
            ModelPartData arm = top.addChild(name + "_arm", ModelPartBuilder.create().uv(0, 40).cuboid(-1, 0, -1, 2, 13, 2),
                    ModelTransform.of(side * 7, -4, 0, -1.2f, 0, -side * 0.15f));
            ModelPartData hand = arm.addChild("forearm", ModelPartBuilder.create().uv(0, 40).cuboid(-1, 0, -1, 2, 11, 2),
                    ModelTransform.of(0, 13, 0, -0.35f, 0, 0));
            for (int f = -1; f <= 1; f++) {
                hand.addChild("finger" + (f + 1), ModelPartBuilder.create().uv(12, 40).cuboid(0, 0, 0, 1, 5, 1),
                        ModelTransform.of(f * 1.2f - 0.5f, 10, -0.5f, -0.3f, 0, f * -0.25f));
            }
            root.addChild(name + "_leg", ModelPartBuilder.create().uv(0, 40).cuboid(-1, 0, -1, 2, 11, 2),
                    ModelTransform.pivot(side * 3, 13, 2));
        }
        return TexturedModelData.of(data, 64, 64);
    }

    // One piece of spine with ribs and a knob sticking out the back
    private static ModelPartBuilder segment(int width, int height) {
        return ModelPartBuilder.create()
                .uv(0, 16).cuboid(-width / 2f, -height, -2, width, height, 4)
                .uv(36, 16).cuboid(-1, -height + 1, 2, 2, 2, 2)
                .uv(0, 30).cuboid(-width / 2f - 0.5f, -height + 1, -2.5f, width + 1, 1, 1)
                .uv(0, 30).cuboid(-width / 2f - 0.5f, -height + 3, -2.5f, width + 1, 1, 1);
    }

    // The head has sudden violent fits
    private static class ToyModel extends Model {
        private final ModelPart head;

        ToyModel(ModelPart root) {
            super(root);
            head = root.getChild("spine1").getChild("spine2").getChild("spine3").getChild("head");
        }

        @Override
        public void setAngles(Horror e, float limb, float distance, float age, float headYaw, float headPitch) {
            super.setAngles(e, limb, distance, age, headYaw, headPitch);
            boolean fit = ((int) age / 12) % 3 != 0;
            head.roll = fit ? (float) Math.sin(age * 7.3f) * 0.7f : 0.3f;
            head.yaw = fit ? (float) Math.sin(age * 11.1f) * 0.6f : 0;
            head.pitch = -1.15f + (fit ? (float) Math.sin(age * 5.7f) * 0.25f : 0);
        }
    }

    private static class Model extends SinglePartEntityModel<Horror> {
        private final ModelPart root;

        Model(ModelPart root) { this.root = root; }

        @Override
        public ModelPart getPart() { return root; }

        @Override
        public void setAngles(Horror e, float limb, float distance, float age, float headYaw, float headPitch) {
            if (!root.hasChild("left_leg")) return;
            root.getChild("left_leg").pitch = (float) Math.sin(age * 0.4f) * 0.4f;
            root.getChild("right_leg").pitch = (float) -Math.sin(age * 0.4f) * 0.4f;
        }
    }

    private static class Custom extends MobEntityRenderer<Horror, Model> {
        private final Identifier texture;

        Custom(EntityRendererFactory.Context c, EntityModelLayer layer, String name) {
            super(c, name.equals("toymaker") ? new ToyModel(c.getPart(layer)) : new Model(c.getPart(layer)), 0.6f);
            texture = id("textures/entity/" + name + ".png");
            if (name.equals("tutor") || name.equals("toymaker")) {
                addFeature(new EyesFeatureRenderer<Horror, Model>(this) {
                    @Override
                    public RenderLayer getEyesTexture() {
                        return RenderLayer.getEyes(id("textures/entity/" + name + "_glow.png"));
                    }
                });
            }
        }

        @Override
        public Identifier getTexture(Horror e) { return texture; }
    }

    // Wears the skin of the nearest player
    private static class MimicRenderer extends BipedEntityRenderer<Horror, PlayerEntityModel<Horror>> {
        MimicRenderer(EntityRendererFactory.Context c) {
            super(c, new PlayerEntityModel<>(c.getPart(EntityModelLayers.PLAYER), false), 0.5f);
            // The one giveaway: its eyes
            addFeature(new EyesFeatureRenderer<Horror, PlayerEntityModel<Horror>>(this) {
                @Override
                public RenderLayer getEyesTexture() {
                    return RenderLayer.getEyes(id("textures/entity/mimic_glow.png"));
                }
            });
        }

        @Override
        public Identifier getTexture(Horror e) {
            MinecraftClient client = MinecraftClient.getInstance();
            AbstractClientPlayerEntity best = client.player;
            for (AbstractClientPlayerEntity p : client.world.getPlayers()) {
                if (p.squaredDistanceTo(e) < best.squaredDistanceTo(e)) best = p;
            }
            return best.getSkinTextures().texture();
        }
    }
}
