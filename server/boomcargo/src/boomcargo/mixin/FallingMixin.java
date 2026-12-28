package boomcargo.mixin;

import boomcargo.BoomCargo;
import net.minecraft.world.entity.item.*;
import net.minecraft.world.level.ItemLike;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(FallingBlockEntity.class)
public abstract class FallingMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/FallingBlockEntity;spawnAtLocation(Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/entity/item/ItemEntity;"))
    private ItemEntity boomcargo$keepContents(FallingBlockEntity self, ItemLike item) {
        if (self.blockData != null && self.getPersistentData().getBoolean(BoomCargo.MARK)) {
            BoomCargo.rescue(self);
            return null;
        }
        return self.spawnAtLocation(item);
    }
}
