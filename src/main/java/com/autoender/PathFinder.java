package com.autoender;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;

import java.util.*;

/** A* trên lưới block: đi bộ, bước lên 1 block, rơi tối đa 3 block, tránh dung nham/lửa... */
public final class PathFinder {
    private static final int MAX_NODES = 40000;
    private static final double EYE = 1.62;
    private static final int[][] DIRS = {{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};
    private static final Set<Block> DANGER = Set.of(Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.CAMPFIRE,
            Blocks.SOUL_CAMPFIRE, Blocks.MAGMA_BLOCK, Blocks.CACTUS, Blocks.SWEET_BERRY_BUSH,
            Blocks.COBWEB, Blocks.POWDER_SNOW, Blocks.WITHER_ROSE);

    private static final class Node {
        final BlockPos pos; double g, f; Node parent; boolean closed;
        Node(BlockPos p) { pos = p; }
    }

    private PathFinder() {}

    public static List<BlockPos> find(ClientWorld w, BlockPos start, Vec3d goal, double range) {
        if (!standable(w, start)) {
            if (standable(w, start.up())) start = start.up();
            else if (standable(w, start.down())) start = start.down();
        }
        Map<Long, Node> all = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        Node s = new Node(start);
        s.g = 0; s.f = h(start, goal);
        all.put(start.asLong(), s);
        open.add(s);
        int count = 0;
        while (!open.isEmpty() && count++ < MAX_NODES) {
            Node cur = open.poll();
            if (cur.closed) continue;
            cur.closed = true;
            if (isGoal(cur.pos, goal, range)) return build(cur);
            BlockPos c = cur.pos;
            for (int[] d : DIRS) {
                int dx = d[0], dz = d[1];
                if (dx != 0 && dz != 0) {
                    if (!clear(w, c.add(dx, 0, 0)) || !clear(w, c.add(0, 0, dz))) continue;
                    BlockPos t = c.add(dx, 0, dz);
                    if (standable(w, t)) relax(w, all, open, cur, t, 1.414, goal);
                    continue;
                }
                BlockPos side = c.add(dx, 0, dz);
                if (standable(w, side)) {
                    relax(w, all, open, cur, side, 1.0, goal);
                } else {
                    BlockPos up = side.up();
                    if (standable(w, up) && passable(w, c.up(2))) {
                        relax(w, all, open, cur, up, 2.0, goal);
                    } else if (clear(w, side)) {
                        for (int drop = 1; drop <= 3; drop++) {
                            BlockPos dn = side.down(drop);
                            if (standable(w, dn)) { relax(w, all, open, cur, dn, 1.0 + drop * 0.5, goal); break; }
                            if (!passable(w, dn)) break;
                        }
                    }
                }
            }
        }
        return null;
    }

    private static void relax(ClientWorld w, Map<Long, Node> all, PriorityQueue<Node> open, Node from, BlockPos to, double cost, Vec3d goal) {
        if (w.getBlockState(to).getFluidState().isIn(FluidTags.WATER)) cost += 4;
        Node n = all.computeIfAbsent(to.asLong(), k -> { Node x = new Node(to); x.g = Double.MAX_VALUE; return x; });
        if (n.closed) return;
        double g = from.g + cost;
        if (g < n.g) {
            n.g = g; n.parent = from; n.f = g + h(to, goal);
            open.add(n);
        }
    }

    private static double h(BlockPos p, Vec3d goal) {
        double dx = p.getX() + 0.5 - goal.x, dy = p.getY() + EYE - goal.y, dz = p.getZ() + 0.5 - goal.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static boolean isGoal(BlockPos p, Vec3d goal, double range) {
        return h(p, goal) <= range;
    }

    private static List<BlockPos> build(Node end) {
        LinkedList<BlockPos> out = new LinkedList<>();
        for (Node n = end; n != null; n = n.parent) out.addFirst(n.pos);
        if (!out.isEmpty()) out.removeFirst(); // bỏ ô đang đứng
        return new ArrayList<>(out);
    }

    private static boolean loaded(ClientWorld w, BlockPos p) {
        return !w.isOutOfHeightLimit(p) && w.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4);
    }

    static boolean passable(ClientWorld w, BlockPos p) {
        if (!loaded(w, p)) return false;
        BlockState s = w.getBlockState(p);
        if (DANGER.contains(s.getBlock())) return false;
        if (s.getFluidState().isIn(FluidTags.LAVA)) return false;
        return s.getCollisionShape(w, p).isEmpty();
    }

    private static boolean clear(ClientWorld w, BlockPos p) {
        return passable(w, p) && passable(w, p.up());
    }

    private static boolean solidTop(ClientWorld w, BlockPos p) {
        if (!loaded(w, p)) return false;
        BlockState s = w.getBlockState(p);
        if (DANGER.contains(s.getBlock())) return false;
        VoxelShape sh = s.getCollisionShape(w, p);
        return !sh.isEmpty() && sh.getMax(Direction.Axis.Y) <= 1.0;
    }

    static boolean standable(ClientWorld w, BlockPos p) {
        return clear(w, p) && solidTop(w, p.down());
    }
}
