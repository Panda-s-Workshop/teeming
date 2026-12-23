package com.panda.teeming.fabric.client;

import com.panda.teeming.DevExit;
import com.panda.teeming.client.ClientSinks;
import com.panda.teeming.client.TeemingClientInit;
import com.panda.teeming.client.mob.CreatureLayers;
import com.panda.teeming.client.mob.MobRenderers;
import com.panda.teeming.client.trophy.TrophyItemRenderer;
import com.panda.teeming.client.trophy.TrophyRenderer;
import com.panda.teeming.registry.ModBlockEntities;
import com.panda.teeming.trophy.TrophyBlockEntity;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/**
 * The Fabric client entry point: hands the common client registrations to vanilla's client registries and Fabric API's
 * events. A renderer is registered under the id of the entity or block entity type it draws.
 */
public final class TeemingFabricClient implements ClientModInitializer {
    private static final BlockEntityRendererProvider<TrophyBlockEntity, TrophyRenderer.State> TROPHY = TrophyRenderer::new;

    @Override
    public void onInitializeClient() {
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> DevExit.onClientStopping());
        TeemingClientInit.init();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> TeemingClientInit.tick());
        MobRenderers.register(new ClientSinks.Renderers() {
            @Override
            public <E extends Entity> void register(EntityType<? extends E> type, EntityRendererProvider<E> provider) {
                Registry.register(BuiltInClientRegistries.ENTITY_RENDERER, BuiltInRegistries.ENTITY_TYPE.getKey(type), provider);
            }
        });
        CreatureLayers.register((layer, definition) -> ModelLayerRegistry.registerModelLayer(layer, definition::get));
        Registry.register(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER, BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(ModBlockEntities.TROPHY.get()), TROPHY);
        Registry.register(BuiltInClientRegistries.SPECIAL_MODEL_RENDERER_TYPE, TrophyItemRenderer.TYPE, TrophyItemRenderer.Unbaked.MAP_CODEC);
    }
}
