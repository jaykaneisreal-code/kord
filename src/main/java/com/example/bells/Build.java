package com.example.bells;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LadderBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.*;

// Level builders. Fixed seeds keep every maze and hiding place the same in every world.
final class Build {
    static void set(ServerWorld w, int x, int y, int z, Block block) {
        w.setBlockState(new BlockPos(x, y, z), block.getDefaultState(), Block.NOTIFY_LISTENERS);
    }

    static void box(ServerWorld w, int x1, int y1, int z1, int x2, int y2, int z2, Block block) {
        for (int x = x1; x <= x2; x++)
            for (int y = y1; y <= y2; y++)
                for (int z = z1; z <= z2; z++) set(w, x, y, z, block);
    }

    // true = wall. Cells are (step-1) wide with 1 thick walls
    static boolean[][] maze(int cells, int step, long seed) {
        Random r = new Random(seed);
        int size = cells * step + 1;
        boolean[][] wall = new boolean[size][size];
        for (int x = 0; x < size; x++)
            for (int z = 0; z < size; z++) wall[x][z] = x % step == 0 || z % step == 0;
        boolean[][] seen = new boolean[cells][cells];
        Deque<int[]> path = new ArrayDeque<>();
        path.push(new int[]{0, 0});
        seen[0][0] = true;
        while (!path.isEmpty()) {
            int[] c = path.peek();
            List<int[]> next = new ArrayList<>();
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = c[0] + d[0], z = c[1] + d[1];
                if (x >= 0 && z >= 0 && x < cells && z < cells && !seen[x][z]) next.add(new int[]{x, z});
            }
            if (next.isEmpty()) {
                path.pop();
                continue;
            }
            int[] n = next.get(r.nextInt(next.size()));
            open(wall, c, n, step);
            seen[n[0]][n[1]] = true;
            path.push(n);
        }
        // A few extra gaps make loops and wide corners
        for (int i = 0; i < cells * 2; i++) {
            int x = r.nextInt(cells - 1), z = r.nextInt(cells - 1);
            open(wall, new int[]{x, z}, r.nextBoolean() ? new int[]{x + 1, z} : new int[]{x, z + 1}, step);
        }
        return wall;
    }

    private static void open(boolean[][] wall, int[] a, int[] b, int step) {
        for (int i = 1; i < step; i++) {
            if (a[0] != b[0]) wall[Math.max(a[0], b[0]) * step][a[1] * step + i] = false;
            else wall[a[0] * step + i][Math.max(a[1], b[1]) * step] = false;
        }
    }

    // Level 1: the flat dimension is already an endless field, so only the house is needed
    static void house(ServerWorld w) {
        box(w, -5, 2, 110, 5, 7, 120, Blocks.AIR);
        box(w, -5, 2, 110, 5, 6, 120, Blocks.DARK_OAK_PLANKS);
        box(w, -4, 2, 111, 4, 5, 119, Blocks.AIR);
        box(w, -5, 7, 110, 5, 7, 120, Blocks.SPRUCE_PLANKS);
        box(w, 0, 2, 110, 0, 3, 110, Blocks.AIR);
        box(w, -5, 3, 114, -5, 4, 115, Blocks.AIR);
        for (int x : new int[]{-4, 4}) {
            set(w, x, 5, 111, Blocks.COBWEB);
            set(w, x, 5, 119, Blocks.COBWEB);
        }
        set(w, 0, 5, 115, Blocks.SOUL_LANTERN);
        set(w, -3, 2, 118, Blocks.CRAFTING_TABLE);
        set(w, 0, 2, 119, Blocks.CHEST);
        if (w.getBlockEntity(new BlockPos(0, 2, 119)) instanceof ChestBlockEntity chest) {
            chest.clear();
            ItemStack box = new ItemStack(Items.MUSIC_DISC_13);
            box.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Broken Music Box"));
            chest.setStack(13, box);
            chest.setStack(3, new ItemStack(Items.BREAD, 3));
            chest.setStack(22, new ItemStack(Items.BONE, 2));
        }
    }

    // Scattered trees with a thick treeline in the distance
    static void trees(ServerWorld w) {
        Random r = new Random(1L);
        for (int i = 0; i < 90; i++) {
            int x = r.nextInt(161) - 80, z = r.nextInt(221) - 60;
            if (Math.abs(x) > 8 || z < -5 || z > 130) tree(w, x, z, 3 + r.nextInt(2));
        }
        for (int i = 0; i < 160; i++) {
            double a = i * Math.PI * 2 / 160;
            tree(w, (int) (Math.cos(a) * 110), 40 + (int) (Math.sin(a) * 110), 4 + r.nextInt(3));
        }
    }

    private static void tree(ServerWorld w, int x, int z, int height) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    if (dx * dx + dz * dz + dy * dy * 2 > 6) continue;
                    w.setBlockState(new BlockPos(x + dx, 2 + height + dy, z + dz), Blocks.OAK_LEAVES.getDefaultState()
                            .with(LeavesBlock.PERSISTENT, true), Block.NOTIFY_LISTENERS);
                }
            }
        }
        box(w, x, 2, z, x, 1 + height, z, Blocks.OAK_LOG);
    }

    // Level 2: roofed maze on floor y=20 with a pit room
    static void stoneMaze(ServerWorld w, Set<BlockPos> bells) {
        boolean[][] wall = maze(12, 4, 2L);
        Random r = new Random(22L);
        Block[] stone = {Blocks.INFESTED_STONE_BRICKS, Blocks.INFESTED_CRACKED_STONE_BRICKS,
                Blocks.INFESTED_MOSSY_STONE_BRICKS, Blocks.INFESTED_STONE};
        box(w, 0, 1, 0, 48, 1, 48, Blocks.BLACK_CONCRETE);
        for (int x = 0; x <= 48; x++) {
            for (int z = 0; z <= 48; z++) {
                set(w, x, 20, z, stone[r.nextInt(4)]);
                set(w, x, 24, z, Blocks.STONE_BRICKS);
                for (int y = 21; y <= 23; y++) set(w, x, y, z, wall[x][z] ? stone[r.nextInt(4)] : Blocks.AIR);
                if (!wall[x][z] && r.nextInt(14) == 0) set(w, x, 21, z, r.nextBoolean() ? Blocks.COBBLESTONE_SLAB : Blocks.COBWEB);
            }
        }
        for (int i = 0; i < 6; i++) set(w, 4 * (1 + r.nextInt(11)) + 1, 23, 4 * (1 + r.nextInt(11)) + 1, Blocks.SOUL_LANTERN);
        box(w, 21, 20, 21, 27, 23, 27, Blocks.AIR);
        box(w, 22, 2, 22, 26, 19, 26, Blocks.AIR);
        for (int[] c : new int[][]{{47, 47}, {1, 45}, {45, 1}, {31, 15}}) {
            box(w, c[0], 21, c[1], c[0], 22, c[1], Blocks.AIR);
            set(w, c[0], 21, c[1], Blocks.BELL);
            bells.add(new BlockPos(c[0], 21, c[1]));
        }
    }

    // Level 3: floors at y=1 and y=26 joined by a ladder
    static void monument(ServerWorld w) {
        box(w, -13, 2, -13, 13, 34, 13, Blocks.AIR);
        for (int y = 2; y <= 34; y++) {
            for (int i = -13; i <= 13; i++) {
                set(w, i, y, -13, Blocks.DEEPSLATE_BRICKS);
                set(w, i, y, 13, Blocks.DEEPSLATE_BRICKS);
                set(w, -13, y, i, Blocks.DEEPSLATE_BRICKS);
                set(w, 13, y, i, Blocks.DEEPSLATE_BRICKS);
            }
        }
        box(w, -12, 26, -12, 12, 26, 12, Blocks.POLISHED_DEEPSLATE);
        box(w, -5, 26, -5, 5, 26, 5, Blocks.AIR);
        box(w, -12, 2, 0, -12, 26, 0, Blocks.AIR);
        for (int y = 2; y <= 26; y++) {
            w.setBlockState(new BlockPos(-12, y, 0), Blocks.LADDER.getDefaultState().with(LadderBlock.FACING, Direction.EAST), 2);
        }
        for (int x : new int[]{-9, 9})
            for (int z : new int[]{-9, 9}) {
                set(w, x, 2, z, Blocks.SOUL_LANTERN);
                set(w, x, 27, z, Blocks.SOUL_LANTERN);
            }
    }

    // Level 4: low colourful maze with tall rooms and crawl tunnels
    static void playPlace(ServerWorld w, Set<BlockPos> toys) {
        boolean[][] wall = maze(10, 4, 4L);
        Random r = new Random(44L);
        Block[] colour = {Blocks.RED_WOOL, Blocks.BLUE_WOOL, Blocks.YELLOW_WOOL, Blocks.LIME_WOOL};
        box(w, 0, 2, 0, 40, 8, 40, Blocks.AIR);
        for (int x = 0; x <= 40; x++) {
            for (int z = 0; z <= 40; z++) {
                Block c = colour[(x / 8 + z / 8) % 4];
                set(w, x, 1, z, c);
                if (wall[x][z]) box(w, x, 2, z, x, 7, z, c);
                else set(w, x, 4, z, x % 4 == 2 && z % 4 == 2 ? Blocks.SEA_LANTERN : Blocks.WHITE_WOOL);
            }
        }
        for (int i = 0; i < 12; i++) {
            int x = 4 * r.nextInt(10) + 1, z = 4 * r.nextInt(10) + 1;
            box(w, x, 4, z, x + 2, 6, z + 2, Blocks.AIR);
            box(w, x, 7, z, x + 2, 7, z + 2, Blocks.WHITE_WOOL);
        }
        // Crawl spaces, 1 block high (orange ceiling)
        for (int i = 0; i < 14; i++) {
            int x = 4 * (1 + r.nextInt(8)) + 1, z = 4 * (1 + r.nextInt(8)) + 1;
            box(w, x, 3, z, x + 2, 3, z + 2, Blocks.ORANGE_WOOL);
        }
        int[][] spots = {{37, 37}, {1, 37}, {37, 1}, {21, 21}, {9, 29}, {29, 9}, {17, 5}};
        for (int[] s : spots) {
            set(w, s[0], 2, s[1], Blocks.JACK_O_LANTERN);
            toys.add(new BlockPos(s[0], 2, s[1]));
        }
    }

    // Level 5: a huge sloping floor
    static void tilted(ServerWorld w) {
        for (int x = -40; x <= 40; x++) {
            for (int z = -40; z <= 40; z++) {
                int top = 2 + (x + 40) / 5;
                box(w, x, 2, z, x, 20, z, Blocks.AIR);
                box(w, x, 2, z, x, top, z, (x + z & 1) == 0 ? Blocks.WHITE_CONCRETE : Blocks.LIGHT_GRAY_CONCRETE);
            }
        }
    }

    // Level 6: bookshelf maze 100 blocks tall with a roof
    static void library(ServerWorld w) {
        boolean[][] wall = maze(8, 5, 6L);
        for (int x = 0; x <= 40; x++) {
            for (int z = 0; z <= 40; z++) {
                set(w, x, 1, z, Blocks.DARK_OAK_PLANKS);
                set(w, x, 102, z, x % 5 == 2 && z % 5 == 2 ? Blocks.GLOWSTONE : Blocks.SPRUCE_PLANKS);
                for (int y = 2; y <= 101; y++) set(w, x, y, z, wall[x][z] ? Blocks.BOOKSHELF : Blocks.AIR);
                if (x % 10 == 3 && z % 10 == 3 && !wall[x][z]) set(w, x, 8, z, Blocks.GLOWSTONE);
            }
        }
        // Clear the space in front of the first book
        box(w, 1, 2, 1, 4, 5, 9, Blocks.AIR);
    }

    // Where you go if you move: a red cave of chambers joined by winding tunnels.
    // Returns the far-away spots where the key can be.
    static List<BlockPos> hell(ServerWorld w) {
        Random r = new Random(9L);
        // x, z, radius, height
        int[][] rooms = {{8, 8, 5, 4}, {10, 30, 7, 6}, {8, 54, 5, 4}, {30, 34, 8, 7},
                {34, 10, 5, 5}, {52, 14, 7, 5}, {54, 40, 6, 6}, {38, 54, 7, 5}};
        int[][] tunnels = {{0, 1}, {1, 2}, {1, 3}, {3, 4}, {4, 5}, {5, 6}, {6, 7}, {3, 7}};
        int[][] height = new int[65][65]; // 0 = solid rock

        for (int[] room : rooms) carve(height, room[0], room[1], room[2], room[3], r);
        for (int[] t : tunnels) {
            double x = rooms[t[0]][0], z = rooms[t[0]][1];
            int endX = rooms[t[1]][0], endZ = rooms[t[1]][1];
            while (Math.hypot(endX - x, endZ - z) > 1) {
                double angle = Math.atan2(endZ - z, endX - x) + (r.nextDouble() - 0.5) * 2;
                x += Math.cos(angle);
                z += Math.sin(angle);
                carve(height, (int) Math.round(x), (int) Math.round(z), 2, 3, r);
            }
        }

        Block[] rock = {Blocks.NETHERRACK, Blocks.NETHERRACK, Blocks.NETHER_WART_BLOCK, Blocks.RED_NETHER_BRICKS};
        List<BlockPos> spots = new ArrayList<>();
        for (int x = 0; x <= 64; x++) {
            for (int z = 0; z <= 64; z++) {
                set(w, x, 1, z, rock[r.nextInt(4)]);
                for (int y = 2; y <= 10; y++) {
                    set(w, x, y, z, y < 2 + height[x][z] ? Blocks.AIR : rock[r.nextInt(4)]);
                }
                if (height[x][z] == 0) continue;
                if (r.nextInt(45) == 0) set(w, x, 2 + height[x][z], z, Blocks.SHROOMLIGHT);
                if (Math.hypot(x - 8, z - 8) > 30) spots.add(new BlockPos(x, 2, z));
            }
        }
        return spots;
    }

    // A rough round hole with a ragged edge and uneven roof
    private static void carve(int[][] height, int cx, int cz, int radius, int tall, Random r) {
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                if (x < 1 || z < 1 || x > 63 || z > 63) continue;
                if (Math.hypot(x - cx, z - cz) > radius - r.nextDouble() * 0.8) continue;
                height[x][z] = Math.max(height[x][z], tall - r.nextInt(2));
            }
        }
    }
}
