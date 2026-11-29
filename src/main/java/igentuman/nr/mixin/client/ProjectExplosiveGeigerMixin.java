package igentuman.nr.mixin.client;

import igentuman.nr.network.ClientRadiationCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@Mixin(targets = "lil1llilol11.lo1i1iloioil.lo1o1io000ll0l1oi0oi011l", remap = false)
public abstract class ProjectExplosiveGeigerMixin {
    // Ambient rate in Sv/h shown on the dial and readout.
    @Shadow private static float lllo0i1lil0lioi010lil111;
    // Ticks since the last server rate packet; PE zeroes the rate once it passes 100.
    @Shadow private static int l0111oo00l0ii1i10000l1io;

    @Inject(method = "onClientTick", at = @At("HEAD"), remap = false)
    private static void nr$updateGeigerFromNR(ClientTickEvent.Post event, CallbackInfo ci) {
        nr$readNRRate();
    }

    @Inject(method = "ll1ol00o111oioool0l011lo(F)V", at = @At("TAIL"), remap = false)
    private static void nr$syncGeiger(float rate, CallbackInfo ci) {
        nr$readNRRate();
    }

    private static void nr$readNRRate() {
        lllo0i1lil0lioi010lil111 = (float) Math.min(Float.MAX_VALUE, ClientRadiationCache.svPerHourAmbient());
        l0111oo00l0ii1i10000l1io = 0;
    }
}
