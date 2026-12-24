package com.example.bells;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.block.Blocks;
import net.minecraft.block.LecternBlock;
import net.minecraft.block.entity.LecternBlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.WrittenBookContentComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.StopSoundS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.scoreboard.*;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.RawFilteredPair;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.*;

public class Bells implements ModInitializer {
    public static final EntityType<Horror> MIMIC = register("mimic", 0.6f, 1.8f);
    public static final EntityType<Horror> TUTOR = register("tutor", 0.7f, 3.5f);
    public static final EntityType<Horror> JESUS = register("jesus", 1.4f, 3.0f);
    public static final EntityType<Horror> TOYMAKER = register("toymaker", 0.8f, 1.9f);

    private static EntityType<Horror> register(String name, float width, float height) {
        EntityType<Horror> type = Registry.register(Registries.ENTITY_TYPE, Identifier.of("whenthebells", name),
                EntityType.Builder.<Horror>create(Horror::new, SpawnGroup.MONSTER).dimensions(width, height).build(name));
        FabricDefaultAttributeRegistry.register(type, ZombieEntity.createZombieAttributes());
        return type;
    }

    public static final EntityType<Horror> MELTED = register("melted", 0.8f, 2.0f);
    public static final EntityType<Horror> MISSING = register("missing", 1.0f, 1.0f);
    public static final EntityType<Horror> WATCHER = register("watcher", 1.0f, 1.0f);

    // Short lived scares, and who each one is for
    private final Map<Horror, UUID> ghosts = new HashMap<>();

    // Walking pace is about 0.215 blocks a tick, sprinting about 0.28
    private static final double WALK = 0.215;
    private static final String[] NAMES = {"The Field", "The Maze", "The Monument", "The Play Place", "Tilting", "The Library"};
    private final Random random = new Random();
    private final Map<UUID, Run> runs = new HashMap<>();

    // Monsters made with /spawn, and who each one is hunting
    private final Map<Horror, UUID> pets = new HashMap<>();

    private static class Run {
        int level, ticks, stage, timer, still, found;
        int nextStill = 1200; // none in the first minute
        ServerWorld world, home;
        BlockPos homePos, target;
        Vec3d frozenAt, resume;
        boolean inHell;
        Horror monster;
        ItemFrameEntity frame;
        final Set<BlockPos> goals = new HashSet<>();
        final Set<BlockPos> savedGoals = new HashSet<>();
        final List<Entity> spawned = new ArrayList<>();
    }

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(Screen.ID, Screen.CODEC);

        // /bells level 1-6 is for testing (needs cheats)
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
                CommandManager.literal("bells").requires(s -> s.hasPermissionLevel(2))
                        .then(CommandManager.literal("level")
                                .then(CommandManager.argument("number", IntegerArgumentType.integer(1, 6)).executes(c -> {
                                    ServerPlayerEntity player = c.getSource().getPlayerOrThrow();
                                    Run old = runs.get(player.getUuid());
                                    if (old != null) leave(player, old);
                                    score(player, "bells_done").setScore(0);
                                    score(player, "bells_level").setScore(IntegerArgumentType.getInteger(c, "number") - 1);
                                    enter(player);
                                    return 1;
                                })))));

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> {
            var root = CommandManager.literal("spawn").requires(s -> s.hasPermissionLevel(2));
            Map<String, EntityType<Horror>> types = Map.of("mimic", MIMIC, "tutor", TUTOR, "jesus", JESUS, "toymaker", TOYMAKER);
            types.forEach((name, type) -> root.then(CommandManager.literal(name).executes(c -> {
                ServerPlayerEntity player = c.getSource().getPlayerOrThrow();
                Vec3d ahead = player.getPos().add(Vec3d.fromPolar(0, player.getYaw()).multiply(10));
                Horror horror = type.create(player.getServerWorld());
                horror.refreshPositionAndAngles(ahead.x, player.getY(), ahead.z, 0f, 0f);
                horror.setPersistent();
                player.getServerWorld().spawnEntity(horror);
                pets.put(horror, player.getUuid());
                return 1;
            })));
            root.then(CommandManager.literal("feast").executes(c -> {
                send(c.getSource().getPlayerOrThrow(), 1, 100);
                return 1;
            }));
            root.then(CommandManager.literal("scare").executes(c -> {
                scare(c.getSource().getPlayerOrThrow());
                return 1;
            }));
            root.then(CommandManager.literal("image").executes(c -> {
                image(c.getSource().getPlayerOrThrow());
                return 1;
            }));
            root.then(CommandManager.literal("dont_move").executes(c -> {
                ServerPlayerEntity player = c.getSource().getPlayerOrThrow();
                Run run = runs.get(player.getUuid());
                if (run == null) { // outside the levels, make a short visit just for this
                    run = new Run();
                    run.level = -1;
                    run.world = player.getServerWorld();
                    runs.put(player.getUuid(), run);
                }
                if ((run.level != -1 && run.level != 3 && run.level != 5) || run.inHell) {
                    say(player, "Use this outside the levels, or in level 4 or 6");
                    return 0;
                }
                run.still = 160;
                run.frozenAt = null;
                send(player, 2, run.still);
                play(player, SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1f, 0.6f);
                return 1;
            }));
            root.then(CommandManager.literal("flash").executes(c -> {
                send(c.getSource().getPlayerOrThrow(), 5, 2);
                return 1;
            }));
            root.then(CommandManager.literal("clear").executes(c -> {
                pets.keySet().forEach(Entity::discard);
                pets.clear();
                return 1;
            }));
            dispatcher.register(root);
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> pets.entrySet().removeIf(entry -> {
            Horror horror = entry.getKey();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getValue());
            if (horror.isRemoved() || player == null || !player.isAlive() || player.getWorld() != horror.getWorld()) {
                horror.discard();
                return true;
            }
            if (horror.getType() == JESUS && horror.age < 100) {
                horror.face(player.getPos());
                return false;
            }
            if (horror.getType() == MIMIC) {
                mimicBrain(horror, player);
                return false;
            }
            if (horror.getType() == TUTOR) {
                if (!tutorBrain(horror, player)) return false;
                play(player, SoundEvents.ENTITY_GHAST_SCREAM, 1f, 0.6f);
                player.damage(player.getServerWorld().getDamageSources().magic(), 8f);
                horror.discard();
                return true;
            }
            double speed = horror.getType() == TUTOR ? 0.3 : horror.getType() == MIMIC ? WALK : 0.15;
            if (horror.glide(player.getPos(), speed) >= 1.3) return false;
            play(player, SoundEvents.ENTITY_GHAST_SCREAM, 1f, 0.6f);
            player.damage(player.getServerWorld().getDamageSources().magic(), 8f);
            horror.discard();
            return true;
        }));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                if (!player.isAlive() || player.isSpectator()) continue;
                if (random.nextInt(2000) == 0) image(player); // about every 100 seconds
                if (player.getServerWorld() == server.getOverworld() && random.nextInt(6000) == 0) scare(player);
            }
            ghosts.entrySet().removeIf(entry -> {
                Horror ghost = entry.getKey();
                ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getValue());
                boolean over = ghost.isRemoved() || player == null || player.getWorld() != ghost.getWorld() || ghost.age > 60;
                if (!over && ghost.getType() == MELTED) {
                    over = ghost.glide(player.getPos(), 1.1) < 1.3;
                    // glitchy noise while it rushes in
                    play(player, SoundEvents.BLOCK_NOTE_BLOCK_BIT.value(), 2f, 0.5f + random.nextFloat() * 1.5f);
                } else if (!over) {
                    ghost.face(player.getPos());
                }
                if (over) ghost.discard();
                return over;
            });
        });

        UseBlockCallback.EVENT.register((user, world, hand, hit) -> {
            if (world.isClient || !(user instanceof ServerPlayerEntity player)) return ActionResult.PASS;
            Run run = runs.get(player.getUuid());
            if (run == null || world != player.getServerWorld()) return ActionResult.PASS;
            ItemStack held = player.getStackInHand(hand);
            if (run.level == 1 && (held.isOf(Items.TORCH) || held.isOf(Items.SOUL_TORCH) || held.isOf(Items.REDSTONE_TORCH))) {
                held.decrement(1);
                player.sendMessage(Text.literal("The dark swallows it."), true);
                return ActionResult.FAIL;
            }
            if (run.goals.remove(hit.getBlockPos())) {
                collect(player, run, hit.getBlockPos());
                return ActionResult.SUCCESS;
            }
            return ActionResult.PASS;
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayerEntity player : List.copyOf(server.getPlayerManager().getPlayerList())) {
                if (score(player, "bells_done").getScore() == 1) {
                    if (!player.isSpectator()) theEnd(player);
                    if (player.age % 40 == 0) send(player, 4, 100); // black screen
                    continue;
                }
                if (!player.isAlive()) continue;
                Run run = runs.get(player.getUuid());
                boolean quiet = run != null && (run.level == 1 || run.level == 3);
                if (!quiet && random.nextInt(500) == 0) noise(player);
                boolean busy = run != null && (run.still > 0 || (run.level == 2 && run.stage == 4));
                if (!busy && random.nextInt(2400) == 0) send(player, 1, 100);
                if (run != null) {
                    tick(player, run);
                } else if (player.getServerWorld().getRegistryKey().getValue().getNamespace().equals("whenthebells")) {
                    restoreMode(player);
                    player.removeStatusEffect(StatusEffects.DARKNESS);
                    BlockPos spawn = server.getOverworld().getSpawnPos();
                    player.teleport(server.getOverworld(), spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, 0f, 0f);
                } else if (player.isSleeping() && player.getSleepTimer() >= 60
                        && player.getServerWorld().getTimeOfDay() >= score(player, "bells_ready").getScore()) {
                    enter(player);
                }
            }
        });

        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, player, alive) -> {
            Run run = runs.get(player.getUuid());
            if (!alive && run != null && run.level == -1) {
                runs.remove(player.getUuid()); // a test run: progress is kept
            } else if (!alive && run != null) {
                score(player, "bells_level").setScore(0);
                finish(player, run);
                player.sendMessage(Text.literal("You died. Back to the first level."), false);
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            runs.values().forEach(run -> run.spawned.forEach(Entity::discard));
            runs.clear();
            ghosts.keySet().forEach(Entity::discard);
            ghosts.clear();
            pets.keySet().forEach(Entity::discard);
            pets.clear();
        });
    }

    private void ghost(ServerPlayerEntity player, EntityType<Horror> type, Vec3d pos) {
        Horror ghost = type.create(player.getServerWorld());
        ghost.refreshPositionAndAngles(pos.x, pos.y, pos.z, 0f, 0f);
        ghost.face(player.getPos());
        player.getServerWorld().spawnEntity(ghost);
        ghosts.put(ghost, player.getUuid());
    }

    // The melted thing rushing at your face. It never hurts you.
    private void scare(ServerPlayerEntity player) {
        Vec3d ahead = player.getPos().add(Vec3d.fromPolar(0, player.getYaw()).multiply(14));
        play(player, SoundEvents.ENTITY_GHAST_SCREAM, 0.8f, 1.8f);
        ghost(player, MELTED, ahead);
    }

    // A floating picture that stares for 3 seconds
    private void image(ServerPlayerEntity player) {
        float yaw = player.getYaw() + random.nextInt(81) - 40;
        Vec3d pos = player.getPos().add(Vec3d.fromPolar(0, yaw).multiply(5 + random.nextInt(6)))
                .add(0, 0.5 + random.nextDouble() * 2, 0);
        ghost(player, random.nextBoolean() ? MISSING : WATCHER, pos);
    }

    // Puts a walker on solid ground somewhere near the player
    private void placeNear(Horror horror, ServerPlayerEntity player, int distance) {
        horror.setNoGravity(false);
        for (int i = 0; i < 40; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double x = player.getX() + Math.cos(angle) * distance;
            double z = player.getZ() + Math.sin(angle) * distance;
            for (int dy = 2; dy >= -3; dy--) {
                double y = Math.floor(player.getY()) + dy;
                horror.setPosition(x, y, z);
                if (horror.getWorld().isSpaceEmpty(horror)
                        && !horror.getWorld().getBlockState(BlockPos.ofFloored(x, y - 1, z)).isAir()) return;
            }
        }
        horror.setPosition(player.getX(), player.getY(), player.getZ());
    }

    private void walk(Horror horror, Vec3d to, double speed) {
        horror.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED).setBaseValue(speed);
        if (horror.age % 5 == 0) horror.getNavigation().startMovingTo(to.x, to.y, to.z, 1.0);
    }

    // Has its own moods: follows, wanders off, stares, or copies you. It stays around.
    private void mimicBrain(Horror mimic, ServerPlayerEntity player) {
        mimic.setNoGravity(false);
        double distance = mimic.distanceTo(player);
        if (distance > 30) placeNear(mimic, player, 12);
        if (--mimic.timer <= 0) {
            mimic.mode = random.nextInt(4);
            mimic.timer = 60 + random.nextInt(140);
            mimic.getNavigation().stop();
            if (mimic.mode == 1) {
                mimic.getNavigation().startMovingTo(player.getX() + random.nextInt(21) - 10, player.getY(),
                        player.getZ() + random.nextInt(21) - 10, 1.0);
            }
        }
        mimic.setPose(mimic.mode == 3 && player.isSneaking() ? EntityPose.CROUCHING : EntityPose.STANDING);
        if (mimic.mode == 0 || mimic.mode == 3) {
            if (distance > 3.5) walk(mimic, player.getPos(), distance > 10 ? 0.38 : 0.28);
            else {
                mimic.getNavigation().stop();
                mimic.face(player.getPos());
                if (mimic.mode == 3 && player.handSwinging) mimic.swingHand(Hand.MAIN_HAND);
            }
        } else if (mimic.mode == 2) {
            mimic.face(player.getPos());
        }
    }

    // Stalks, freezes when close, then sprints. Returns true when it catches you.
    private boolean tutorBrain(Horror tutor, ServerPlayerEntity player) {
        tutor.setNoGravity(false);
        double distance = tutor.distanceTo(player);
        if (distance > 32) {
            placeNear(tutor, player, 18);
            tutor.mode = 0;
        }
        if (tutor.mode == 0) {
            walk(tutor, player.getPos(), 0.2);
            if (distance < 9) {
                tutor.mode = 1;
                tutor.timer = 25;
                tutor.getNavigation().stop();
            }
        } else if (tutor.mode == 1) {
            tutor.face(player.getPos());
            if (tutor.timer % 6 == 0) play(player, SoundEvents.BLOCK_NOTE_BLOCK_HAT.value(), 1f, 0.5f);
            if (--tutor.timer <= 0) {
                tutor.mode = 2;
                play(player, SoundEvents.ENTITY_WARDEN_ROAR, 1f, 1.5f);
            }
        } else {
            walk(tutor, player.getPos(), 0.5);
        }
        return distance < 1.6;
    }

    static ScoreAccess score(ServerPlayerEntity player, String name) {
        Scoreboard board = player.getServer().getScoreboard();
        ScoreboardObjective objective = board.getNullableObjective(name);
        if (objective == null) {
            objective = board.addObjective(name, ScoreboardCriterion.DUMMY, Text.literal(name),
                    ScoreboardCriterion.RenderType.INTEGER, false, null);
        }
        return board.getOrCreateScore(player, objective);
    }

    private ServerWorld world(ServerPlayerEntity player, String name) {
        return player.getServer().getWorld(RegistryKey.of(RegistryKeys.WORLD, Identifier.of("whenthebells", name)));
    }

    private void send(ServerPlayerEntity player, int kind, int ticks) {
        ServerPlayNetworking.send(player, new Screen(kind, ticks));
    }

    private void play(ServerPlayerEntity player, SoundEvent sound, float volume, float pitch) {
        player.playSoundToPlayer(sound, SoundCategory.HOSTILE, volume, pitch);
    }

    private void say(ServerPlayerEntity player, String text) {
        player.sendMessage(Text.literal(text), true);
    }

    private void tp(ServerPlayerEntity player, ServerWorld world, double x, double y, double z) {
        player.teleport(world, x, y, z, 0f, 0f);
    }

    private Horror spawn(Run run, ServerWorld world, EntityType<Horror> type, double x, double y, double z) {
        Horror horror = type.create(world);
        horror.refreshPositionAndAngles(x, y, z, 0f, 0f);
        horror.setPersistent();
        world.spawnEntity(horror);
        run.spawned.add(horror);
        return horror;
    }

    private void enter(ServerPlayerEntity player) {
        Run run = new Run();
        run.level = score(player, "bells_level").getScore() % 6;
        run.world = world(player, "level" + (run.level + 1));
        if (run.world == null) return;
        run.home = player.getServerWorld();
        run.homePos = player.getBlockPos();
        player.wakeUp();
        // Adventure mode inside the levels; remember what you were before
        score(player, "bells_mode").setScore(player.interactionManager.getGameMode().getId() + 1);
        player.changeGameMode(GameMode.ADVENTURE);
        runs.put(player.getUuid(), run);
        ServerWorld w = run.world;
        w.getEntitiesByClass(Entity.class, new Box(-64, 0, -64, 64, 120, 64),
                e -> e instanceof Horror || e instanceof ItemFrameEntity || e instanceof ItemEntity).forEach(Entity::discard);

        switch (run.level) {
            case 0 -> {
                Build.house(w);
                Build.trees(w);
                tp(player, w, 0.5, 2, 0.5);
            }
            case 1 -> {
                Build.stoneMaze(w, run.goals);
                tp(player, w, 2.5, 21, 2.5);
            }
            case 2 -> {
                Build.monument(w);
                run.frame = new ItemFrameEntity(w, new BlockPos(0, 2, 0), Direction.UP);
                w.spawnEntity(run.frame);
                run.spawned.add(run.frame);
                run.timer = 100;
                tp(player, w, 0.5, 27, 9.5);
            }
            case 3 -> {
                Build.playPlace(w, run.goals);
                tp(player, w, 2.5, 2, 2.5);
            }
            case 4 -> {
                Build.tilted(w);
                nextTarget(player, run);
                tp(player, w, 0.5, 11, 0.5);
            }
            default -> {
                Build.library(w);
                lectern(run, new BlockPos(2, 2, 7));
                tp(player, w, 2.5, 2, 2.5);
            }
        }
        // A lectern by the start explains each level (level 6 already has its own)
        switch (run.level) {
            case 0 -> guide(w, new BlockPos(0, 2, 4), "Find the house past the trees. Take the music box from its chest. Do not trust what you hear.");
            case 1 -> guide(w, new BlockPos(2, 21, 3), "Right-click the 4 hidden bells. No torches. Watch out for the pit.");
            case 2 -> guide(w, new BlockPos(0, 27, 11), "When the bell rings, find the meat and put it in the frame below. 30 seconds. Feed it twice.");
            case 3 -> guide(w, new BlockPos(2, 2, 3), "Right-click all 7 toys (pumpkins). Hold sneak to crawl. If TIHO appears, DONT MOVE.");
            case 4 -> guide(w, new BlockPos(0, 11, 3), "Walk to the coordinates on your screen. Do it 3 times. F3 shows where you are.");
            default -> {}
        }
        player.sendMessage(Text.literal("Level " + (run.level + 1) + ": " + NAMES[run.level]), false);
    }

    private void guide(ServerWorld w, BlockPos pos, String page) {
        w.setBlockState(pos, Blocks.LECTERN.getDefaultState().with(LecternBlock.HAS_BOOK, true));
        if (w.getBlockEntity(pos) instanceof LecternBlockEntity lectern) {
            ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
            book.set(DataComponentTypes.WRITTEN_BOOK_CONTENT, new WrittenBookContentComponent(
                    RawFilteredPair.of("How to survive"), "???", 0, List.of(RawFilteredPair.of(Text.literal(page))), true));
            lectern.setBook(book);
        }
        // rebuilding over an old lectern drops its book
        w.getEntitiesByClass(ItemEntity.class, new Box(pos).expand(4), e -> e.getStack().isOf(Items.WRITTEN_BOOK))
                .forEach(Entity::discard);
    }

    private void lectern(Run run, BlockPos pos) {
        Build.set(run.world, pos.getX(), pos.getY(), pos.getZ(), Blocks.LECTERN);
        run.goals.add(pos);
    }

    private void book(ServerPlayerEntity player, String title, String page) {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponentTypes.WRITTEN_BOOK_CONTENT, new WrittenBookContentComponent(
                RawFilteredPair.of(title), "???", 0, List.of(RawFilteredPair.of(Text.literal(page))), true));
        player.giveItemStack(book);
    }

    // Right-clicked a bell, toy, lectern or the key
    private void collect(ServerPlayerEntity player, Run run, BlockPos pos) {
        ServerWorld w = player.getServerWorld();
        if (run.inHell) {
            run.inHell = false;
            run.goals.addAll(run.savedGoals);
            tp(player, run.world, run.resume.x, run.resume.y, run.resume.z);
            return;
        }
        if (run.level == 1) {
            play(player, SoundEvents.BLOCK_BELL_USE, 1f, 0.7f);
            if (run.goals.isEmpty()) clear(player, run);
            else say(player, run.goals.size() + " bells left");
        } else if (run.level == 3) {
            Build.set(w, pos.getX(), pos.getY(), pos.getZ(), Blocks.AIR);
            say(player, (7 - run.goals.size()) + "/7 toys");
            if (run.goals.isEmpty()) {
                Vec3d ahead = player.getPos().add(player.getRotationVector().multiply(3));
                run.monster = spawn(run, w, TOYMAKER, ahead.x, player.getY(), ahead.z);
                run.stage = 1;
                run.timer = 0;
            }
        } else if (run.level == 5) {
            Build.set(w, pos.getX(), pos.getY(), pos.getZ(), Blocks.AIR);
            if (run.stage == 0) {
                run.stage = 1;
                book(player, "Read Me", "Find 5 books hidden in the shelves. Read them. Solve them. Each gives one number.");
                for (int[] p : new int[][]{{37, 37}, {3, 37}, {37, 3}, {22, 17}, {13, 28}}) {
                    lectern(run, new BlockPos(p[0], 2, p[1]));
                }
            } else {
                String[] problems = {"(3 + 7) \u00F7 2 = ?", "27 \u00F7 3 = ?", "2 \u00D7 8 - 12 = ?", "\u221A16 = ?", "50 - 43 = ?"};
                book(player, "Book " + (run.found + 1), problems[run.found]);
                run.found++;
                say(player, run.found + "/5 books");
                if (run.found == 5) {
                    run.stage = 2;
                    run.timer = 0;
                }
            }
        }
    }

    private void leave(ServerPlayerEntity player, Run run) {
        run.spawned.forEach(Entity::discard);
        send(player, 0, 0);
        runs.remove(player.getUuid());
        restoreMode(player);
        if (run.level >= 1) player.removeStatusEffect(StatusEffects.DARKNESS);
        player.networkHandler.sendPacket(new StopSoundS2CPacket(null, SoundCategory.RECORDS));
        player.getInventory().remove(stack -> stack.isOf(Items.WRITTEN_BOOK) || stack.isOf(Items.MUSIC_DISC_13),
                -1, player.playerScreenHandler.getCraftingInput());
    }

    // Darkness in levels 2-6, "smile" in levels 2 and 4, disc 13 in the library
    private void atmosphere(ServerPlayerEntity player, Run run) {
        if (run.level < 1) return;
        if (!player.hasStatusEffect(StatusEffects.DARKNESS)) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, -1, 0, false, false));
        }
        if ((run.level == 1 || run.level == 3) && random.nextInt(120) == 0) {
            // Only footsteps and cave noises here
            if (random.nextBoolean()) {
                play(player, SoundEvents.AMBIENT_CAVE.value(), 1f, 0.6f + random.nextFloat() * 0.4f);
            } else {
                Vec3d behind = player.getPos().subtract(player.getRotationVector().multiply(3 + random.nextInt(5)));
                player.getServerWorld().playSound(null, behind.x, behind.y, behind.z, SoundEvents.BLOCK_STONE_STEP,
                        SoundCategory.HOSTILE, 1.5f, 0.6f);
            }
        } else if (run.level == 5 && run.stage != 2 && run.ticks % 3600 == 1) {
            song(player, Identifier.ofVanilla("music_disc.13"));
        }
    }

    private void song(ServerPlayerEntity player, Identifier id) {
        player.playSoundToPlayer(SoundEvent.of(id), SoundCategory.RECORDS, 1f, 1f);
    }

    private void restoreMode(ServerPlayerEntity player) {
        int saved = score(player, "bells_mode").getScore();
        if (saved > 0) player.changeGameMode(GameMode.byId(saved - 1));
        score(player, "bells_mode").setScore(0);
    }

    private void finish(ServerPlayerEntity player, Run run) {
        leave(player, run);
        score(player, "bells_ready").setScore((int) player.getServer().getOverworld().getTimeOfDay() + 48000);
    }

    private void clear(ServerPlayerEntity player, Run run) {
        score(player, "bells_level").setScore((run.level + 1) % 6);
        finish(player, run);
        tp(player, run.home, run.homePos.getX() + 0.5, run.homePos.getY() + 0.6, run.homePos.getZ() + 0.5);
        player.sendMessage(Text.literal("Level cleared."), false);
    }

    private void theEnd(ServerPlayerEntity player) {
        player.changeGameMode(GameMode.SPECTATOR);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, -1, 0, false, false));
        send(player, 4, 100);
        player.networkHandler.sendPacket(new TitleS2CPacket(Text.literal("THE END")));
        player.sendMessage(Text.literal("The bells are silent now. Thank you for playing."), false);
    }

    private void kill(ServerPlayerEntity player) {
        play(player, SoundEvents.ENTITY_GHAST_SCREAM, 1f, 0.5f);
        player.damage(player.getServerWorld().getDamageSources().genericKill(), 1000f);
    }

    private void nextTarget(ServerPlayerEntity player, Run run) {
        int x = random.nextInt(71) - 35, z = random.nextInt(71) - 35;
        run.target = new BlockPos(x, 3 + (x + 40) / 5, z);
    }

    private void noise(ServerPlayerEntity player) {
        SoundEvent[] sounds = {SoundEvents.AMBIENT_CAVE.value(), SoundEvents.ENTITY_ENDERMAN_STARE,
                SoundEvents.BLOCK_WOODEN_DOOR_OPEN, SoundEvents.ENTITY_GHAST_AMBIENT, SoundEvents.BLOCK_GRAVEL_STEP};
        play(player, sounds[random.nextInt(sounds.length)], 1f, 0.5f + random.nextFloat() * 0.4f);
    }

    private void tick(ServerPlayerEntity player, Run run) {
        ServerWorld w = player.getServerWorld();
        run.ticks++;
        if (run.level == 3 && player.isSneaking()) player.setPose(EntityPose.SWIMMING);
        atmosphere(player, run);
        if (run.inHell) return;

        switch (run.level) {
            case -1 -> {
                dontMove(player, run);
                if (run.still == 0 && !run.inHell) runs.remove(player.getUuid());
            }
            case 0 -> field(player, run);
            case 1 -> {
                if (player.getY() < 15) kill(player);
            }
            case 2 -> monument(player, run);
            case 3 -> {
                if (run.stage == 1) toymaker(player, run);
                else dontMove(player, run);
            }
            case 4 -> {
                say(player, "Go to X " + run.target.getX() + "  Y " + run.target.getY() + "  Z " + run.target.getZ());
                if (player.getBlockPos().isWithinDistance(run.target, 3)) {
                    play(player, SoundEvents.BLOCK_BELL_USE, 1f, 0.8f);
                    if (++run.found == 3) clear(player, run);
                    else nextTarget(player, run);
                } else {
                    follower(player, run, w, 600);
                }
            }
            default -> {
                if (run.stage == 2) ending(player, run);
                else {
                    follower(player, run, w, 900);
                    dontMove(player, run);
                }
            }
        }
    }

    // A mimic that shows up after a delay and then stays with you
    private void follower(ServerPlayerEntity player, Run run, ServerWorld w, int delay) {
        if (run.monster == null) {
            if (run.ticks < delay) return;
            run.monster = spawn(run, w, MIMIC, player.getX(), player.getY(), player.getZ());
            placeNear(run.monster, player, 10);
        }
        mimicBrain(run.monster, player);
    }

    private void field(ServerPlayerEntity player, Run run) {
        ServerWorld w = run.world;
        // An original slow tune on note blocks
        float[] tune = {1.0f, 1.19f, 1.06f, 0.0f, 0.89f, 1.0f, 0.75f, 0.0f};
        if (run.ticks % 12 == 0) {
            float note = tune[(run.ticks / 12) % tune.length];
            if (note > 0) play(player, SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value(), 0.6f, note);
        }
        if (player.getInventory().containsAny(s -> s.isOf(Items.MUSIC_DISC_13))) {
            clear(player, run);
            return;
        }

        // Nothing is allowed to live here
        if (run.ticks % 10 == 0) {
            w.getEntitiesByClass(MobEntity.class, player.getBoundingBox().expand(128), e -> !(e instanceof Horror))
                    .forEach(Entity::discard);
        }

        // Footsteps that walk right up to you, from nobody
        if (run.still == 0 && random.nextInt(350) == 0) {
            run.still = 140;
            double angle = random.nextDouble() * Math.PI * 2;
            run.frozenAt = new Vec3d(Math.cos(angle), 0, Math.sin(angle));
        }
        if (run.still > 0) {
            run.still--;
            if (run.still % 9 == 0) {
                Vec3d from = player.getPos().add(run.frozenAt.multiply(1.5 + run.still / 9.0));
                w.playSound(null, from.x, from.y, from.z, SoundEvents.BLOCK_GRASS_STEP, SoundCategory.HOSTILE, 1.5f, 0.7f);
            }
        }

        // Something rustling just behind you
        if (random.nextInt(500) == 0) {
            Vec3d behind = player.getPos().subtract(player.getRotationVector().multiply(5));
            w.playSound(null, behind.x, behind.y, behind.z, SoundEvents.BLOCK_AZALEA_LEAVES_STEP,
                    SoundCategory.HOSTILE, 1.5f, 0.5f);
        }
    }

    private void monument(ServerPlayerEntity player, Run run) {
        ServerWorld w = run.world;
        if (run.monster != null && run.stage >= 2 && (run.stage != 4 || run.timer <= 0) && run.ticks % 14 == 0) play(player, SoundEvents.ENTITY_SLIME_SQUISH, 1f, 0.5f);
        run.timer--;

        if (run.stage == 0 && run.timer <= 0) { // ring and hide the meat
            play(player, SoundEvents.BLOCK_BELL_USE, 1f, 0.6f);
            double x = random.nextBoolean() ? 9.5 : -8.5;
            double z = random.nextInt(19) - 9 + 0.5;
            ItemEntity meat = new ItemEntity(w, x, random.nextBoolean() ? 2 : 27, z, new ItemStack(Items.BEEF), 0, 0, 0);
            meat.setNeverDespawn();
            w.spawnEntity(meat);
            run.spawned.add(meat);
            player.sendMessage(Text.literal("Feed the frame. 30 seconds."), false);
            run.monster = spawn(run, w, JESUS, 0.5, 2, -3.5);
            run.stage = 1;
            run.timer = 600;
        } else if (run.stage == 1) {
            run.monster.face(player.getPos());
            if (run.frame.getHeldItemStack().isOf(Items.BEEF)) {
                run.stage = 2;
            } else if (run.timer <= 0) {
                run.stage = 4;
                run.timer = 100; // stares for 5 more seconds
                send(player, 3, 72000);
                spawn(run, w, TUTOR, -7.5, 2, -7.5);
                spawn(run, w, MIMIC, 7.5, 2, -7.5);
                spawn(run, w, MIMIC, 7.5, 2, 7.5);
            } else if (run.timer % 20 == 0) {
                say(player, (run.timer / 20) + " seconds");
            }
        } else if (run.stage == 2 && run.monster.glide(new Vec3d(0.5, 2, 0.5), 0.15) < 0.5) {
            play(player, SoundEvents.ENTITY_PLAYER_BURP, 1f, 0.5f);
            run.frame.setHeldItemStack(ItemStack.EMPTY);
            run.found++;
            run.stage = 3;
        } else if (run.stage == 3 && run.monster.glide(new Vec3d(0.5, 2, 16), 0.15) < 0.5) {
            run.monster.discard();
            run.monster = null;
            if (run.found == 2) clear(player, run);
            else {
                run.stage = 0;
                run.timer = 240;
            }
        } else if (run.stage == 4) {
            if (run.ticks % 8 == 0) play(player, SoundEvents.BLOCK_NOTE_BLOCK_BIT.value(), 3f, run.ticks % 16 == 0 ? 2f : 1.4f);
            if (run.timer > 0) run.monster.face(player.getPos());
            else if (run.monster.glide(player.getPos(), 0.2) < 1.6) kill(player);
        }
    }

    private void dontMove(ServerPlayerEntity player, Run run) {
        if (run.still == 0) {
            if (run.level != -1 && run.ticks > run.nextStill && random.nextInt(1200) == 0) {
                run.nextStill = run.ticks + 2400; // at least 2 minutes apart
                run.still = 100 + random.nextInt(100);
                send(player, 2, run.still);
                if (run.level != 3) play(player, SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1f, 0.6f);
            }
            return;
        }
        run.still--;
        // Short grace period to react
        if (run.still == 0) run.frozenAt = null;
        else if (run.frozenAt == null) {
            if (run.still <= 80) run.frozenAt = player.getPos(); // time to react
        } else if (player.getPos().squaredDistanceTo(run.frozenAt) > 0.6) toHell(player, run);
    }

    private void toHell(ServerPlayerEntity player, Run run) {
        ServerWorld hell = world(player, "hell");
        send(player, 0, 0);
        run.resume = run.frozenAt;
        run.frozenAt = null;
        run.still = 0;
        run.inHell = true;
        run.savedGoals.clear();
        run.savedGoals.addAll(run.goals);
        run.goals.clear();
        List<BlockPos> spots = Build.hell(hell);
        BlockPos key = spots.get(random.nextInt(spots.size()));
        Build.set(hell, key.getX(), 2, key.getZ(), Blocks.GOLD_BLOCK);
        run.goals.add(key);
        tp(player, hell, 8.5, 2, 8.5);
        player.sendMessage(Text.literal("You moved. Find the golden key block."), false);
    }

    private void toymaker(ServerPlayerEntity player, Run run) {
        run.timer++;
        run.monster.face(player.getPos());
        if (run.timer == 1) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 120, 0, false, false));
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 120, 6, false, false));
        }
        if (run.monster.glide(player.getPos(), 0.08) < 1.5 || run.timer > 100) {
            play(player, SoundEvents.ENTITY_WITHER_DEATH, 0.8f, 0.6f);
            clear(player, run); // being captured counts as finishing
        }
    }

    private void ending(ServerPlayerEntity player, Run run) {
        run.timer++;
        if (run.timer == 40) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 200, 0, false, false));
            play(player, SoundEvents.ENTITY_WITHER_SPAWN, 1f, 0.5f);
            BlockPos under = player.getBlockPos().down();
            Build.set(run.world, under.getX(), under.getY(), under.getZ(), Blocks.AIR);
            player.changeGameMode(GameMode.SPECTATOR);
        }
        if (run.timer > 40 && run.timer < 100) tp(player, run.world, player.getX(), player.getY() - 0.1, player.getZ());
        if (run.timer >= 100) {
            score(player, "bells_done").setScore(1);
            leave(player, run);
            theEnd(player);
        }
    }
}
