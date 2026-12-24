package com.velleagle.ctsonnet.mixin.names;

import com.velleagle.ctsonnet.client.SonnetClient;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** AI の車の名前を、近くにいるときだけ出す（Forge 1.20.1 版は RenderNameTagEvent で同じことをしている）。 */
@Mixin(EntityRenderer.class)
public abstract class NameTagMixin<T extends Entity> {

    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/Entity;D)Z", at = @At("HEAD"), cancellable = true)
    private void ctsonnet$hideFarNames(T entity, double distanceSquared, CallbackInfoReturnable<Boolean> cir) {
        if (SonnetClient.hidesName(entity)) {
            cir.setReturnValue(false);
        }
    }
}
