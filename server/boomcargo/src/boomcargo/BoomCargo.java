package boomcargo;

import com.mojang.logging.LogUtils;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import org.slf4j.Logger;

/** Explosions throw blocks with contents as falling blocks that keep their block entity data. */
@Mod("boomcargo")
public class BoomCargo {
    public static final String MARK = "boomcargo";
    static final Logger LOG = LogUtils.getLogger();
    static final TagKey<Block> STAY = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(MARK, "stay"));
    /** Mods whose blocks form structures or remember positions elsewhere. */
    static final Set<String> STAY_MODS = Set.of("create", "createaddition", "create_thaumaturgy", "waystones", "gravestone", "draconicevolution");
    static final Map<Class<?>, Boolean> STRUCTURE = new HashMap<>();

    public BoomCargo() {
        // LOWEST: land-claim mods have already removed protected blocks from the list.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, BoomCargo::onDetonate);
    }

    static void onDetonate(ExplosionEvent.Detonate e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        Explosion.BlockInteraction how = e.getExplosion().getBlockInteraction();
        if (how == Explosion.BlockInteraction.KEEP || how == Explosion.BlockInteraction.TRIGGER_BLOCK) return;
        Set<BlockPos> thrown = new HashSet<>();
        for (BlockPos p : List.copyOf(e.getAffectedBlocks()))
            if (!thrown.contains(p) && launch(level, p.immutable(), e.getExplosion().center())) thrown.add(p);
        e.getAffectedBlocks().removeIf(thrown::contains);
    }

    static boolean launch(ServerLevel level, BlockPos pos, Vec3 center) {
        BlockState state = level.getBlockState(pos);
        if (!state.hasBlockEntity()) return false;
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || stays(state, be)) return false;
        CompoundTag data;
        try {
            data = be.saveWithoutMetadata(level.registryAccess());
        } catch (RuntimeException x) {
            LOG.error("Cannot save {} at {}, leaving it to the normal explosion", state, pos, x);
            return false;
        }
        if (state.hasProperty(BlockStateProperties.CHEST_TYPE))
            state = state.setValue(BlockStateProperties.CHEST_TYPE, ChestType.SINGLE);
        level.removeBlockEntity(pos); // first, so that the block does not also spill its contents
        FallingBlockEntity f = FallingBlockEntity.fall(level, pos, state);
        f.blockData = data;
        f.getPersistentData().putBoolean(MARK, true);
        RandomSource r = level.random;
        Vec3 dir = f.position().subtract(center).add(r.nextDouble() - .5, 3, r.nextDouble() - .5).normalize();
        f.push(dir);
        smoke(f);
        return true;
    }

    static boolean stays(BlockState state, BlockEntity be) {
        if (state.is(STAY) || state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) || state.hasProperty(BlockStateProperties.BED_PART)) return true;
        String ns = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace();
        if (STAY_MODS.contains(ns)) return true;
        if (!ns.equals("minecraft") && state.hasProperty(BlockStateProperties.CHEST_TYPE)
                && state.getValue(BlockStateProperties.CHEST_TYPE) != ChestType.SINGLE) return true;
        return STRUCTURE.computeIfAbsent(be.getClass(), BoomCargo::isStructure) || hasBounding(state);
    }

    static boolean isStructure(Class<?> c) {
        for (; c != null && c != Object.class; c = c.getSuperclass()) {
            String n = c.getSimpleName();
            if (n.contains("Multiblock") || n.contains("Bounding")) return true;
            for (Class<?> i : c.getInterfaces()) if (i.getSimpleName().contains("Multiblock") || i.getSimpleName().contains("Bounding")) return true;
        }
        return false;
    }

    private static java.lang.reflect.Method attributeHas;
    private static Class<?> boundingClass;
    static {
        try {
            boundingClass = Class.forName("mekanism.common.block.attribute.AttributeHasBounding");
            attributeHas = Class.forName("mekanism.common.block.attribute.Attribute").getMethod("has", BlockState.class, Class.class);
        } catch (ReflectiveOperationException | LinkageError x) {
            LOG.info("Mekanism multi-part check is off: {}", x.toString());
        }
    }

    /** Mekanism machines larger than one block. */
    static boolean hasBounding(BlockState state) {
        if (attributeHas == null) return false;
        try {
            return (Boolean) attributeHas.invoke(null, state, boundingClass);
        } catch (ReflectiveOperationException x) {
            return true;
        }
    }

    static void smoke(FallingBlockEntity f) {
        try {
            f.getClass().getMethod("explosionOverhaul$setCreatedFromExplosion", boolean.class).invoke(f, true);
        } catch (ReflectiveOperationException x) {
            // Explosion Overhaul is not installed: no smoke trail
        }
    }

    /** The block could not land where it fell: put it nearby, or as a last resort drop it with its contents. */
    public static void rescue(FallingBlockEntity f) {
        ServerLevel level = (ServerLevel) f.level();
        BlockState state = f.getBlockState();
        BlockPos at = f.blockPosition();
        BlockPos best = null;
        for (BlockPos p : BlockPos.withinManhattan(at, 6, 6, 6)) {
            if (level.isInWorldBounds(p) && level.isLoaded(p) && level.getBlockState(p).canBeReplaced()
                    && level.getBlockState(p).getFluidState().isEmpty() && !level.getBlockState(p.below()).canBeReplaced()
                    && state.canSurvive(level, p)) { best = p.immutable(); break; }
        }
        BlockPos p = best != null ? best : at;
        if (best != null && level.setBlock(best, state, 3)) {
            BlockEntity be = level.getBlockEntity(best);
            if (be != null) {
                be.loadWithComponents(f.blockData, level.registryAccess());
                be.setChanged();
                level.sendBlockUpdated(best, state, state, 3);
                return;
            }
        }
        CompoundTag full = f.blockData.copy();
        if (!(state.getBlock() instanceof EntityBlock eb)) return;
        BlockEntity be = eb.newBlockEntity(p, state);
        if (be == null) return;
        be.setLevel(level);
        be.loadWithComponents(full, level.registryAccess());
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        StringBuilder carried = new StringBuilder();
        for (ItemStack s : Block.getDrops(state, level, p, be)) {
            if (!s.isEmpty() && !s.getComponentsPatch().isEmpty())
                carried.append(ItemStack.CODEC.encodeStart(ops, s).result().map(Object::toString).orElse(""));
            Block.popResource(level, p, s);
        }
        // Shulker boxes and the like already carry their contents in the dropped item.
        if (be instanceof Container c) for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (!s.isEmpty() && carried.indexOf("\"" + BuiltInRegistries.ITEM.getKey(s.getItem()) + "\"") < 0)
                Containers.dropItemStack(level, p.getX(), p.getY(), p.getZ(), s);
        }
        LOG.warn("No room for {} near {}, dropped it as an item", state, at);
    }
}
