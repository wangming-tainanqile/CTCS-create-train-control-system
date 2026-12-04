package com.cstc;

import com.cstc.block.AtpModuleBlock;
import com.cstc.block.DisplayBlockEntity;
import com.cstc.block.DisplayInteractionBehaviour;
import com.cstc.block.StationDisplayBlock;
import com.cstc.block.TrainComputerBlock;
import com.cstc.block.TrainDisplayBlock;
import com.cstc.config.CSTCConfig;
import com.cstc.network.ModPackets;
import com.cstc.train.TrainProfileStore;
import com.cstc.util.DebugLog;
import com.mojang.logging.LogUtils;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

@Mod(CSTCMod.MODID)
public class CSTCMod {

    public static final String MODID = "cstc";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(BuiltInRegistries.SOUND_EVENT, MODID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MODID);

    public static final DeferredHolder<Block, TrainComputerBlock> TRAIN_COMPUTER_BLOCK =
            BLOCKS.register("train_computer", () -> new TrainComputerBlock());
    public static final DeferredHolder<Block, AtpModuleBlock> ATP_MODULE_BLOCK =
            BLOCKS.register("atp_module", () -> new AtpModuleBlock());
    public static final DeferredHolder<Block, TrainDisplayBlock> TRAIN_DISPLAY_BLOCK =
            BLOCKS.register("train_display", () -> new TrainDisplayBlock());
    public static final DeferredHolder<Block, StationDisplayBlock> STATION_DISPLAY_BLOCK =
            BLOCKS.register("station_display", () -> new StationDisplayBlock());

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DisplayBlockEntity>> DISPLAY_BE =
            BLOCK_ENTITIES.register("display", CSTCMod::buildDisplayBlockEntityType);

    @SuppressWarnings("unchecked")
    private static BlockEntityType<DisplayBlockEntity> buildDisplayBlockEntityType() {
        // BlockEntityType.BlockEntitySupplier is package-private at compile time, so build
        // reflectively. At runtime NeoForge's access transformer makes it public.
        try {
            Class<?> supplierIface = Class.forName(
                    "net.minecraft.world.level.block.entity.BlockEntityType$BlockEntitySupplier");
            java.lang.reflect.Method of = Class.forName(
                            "net.minecraft.world.level.block.entity.BlockEntityType$Builder")
                    .getMethod("of", supplierIface, net.minecraft.world.level.block.Block[].class);
            java.lang.reflect.Method build = Class.forName(
                            "net.minecraft.world.level.block.entity.BlockEntityType$Builder")
                    .getMethod("build", com.mojang.datafixers.types.Type.class);

            java.lang.reflect.Proxy factory = (java.lang.reflect.Proxy) java.lang.reflect.Proxy.newProxyInstance(
                    supplierIface.getClassLoader(), new Class<?>[]{supplierIface},
                    (proxy, method, args) -> {
                        if ("create".equals(method.getName()))
                            return new DisplayBlockEntity(
                                    (net.minecraft.core.BlockPos) args[0],
                                    (net.minecraft.world.level.block.state.BlockState) args[1]);
                        return null;
                    });
            Object builder = of.invoke(null, factory,
                    new net.minecraft.world.level.block.Block[]{
                            TRAIN_DISPLAY_BLOCK.get(), STATION_DISPLAY_BLOCK.get()});
            return (BlockEntityType<DisplayBlockEntity>) build.invoke(builder, (Object) null);
        } catch (Exception e) {
            throw new RuntimeException("[CTCS] Failed to build display block entity type", e);
        }
    }

    public static final DeferredHolder<net.minecraft.world.item.Item, BlockItem> TRAIN_COMPUTER_ITEM =
            ITEMS.registerSimpleBlockItem(TRAIN_COMPUTER_BLOCK);
    public static final DeferredHolder<net.minecraft.world.item.Item, BlockItem> ATP_MODULE_ITEM =
            ITEMS.registerSimpleBlockItem(ATP_MODULE_BLOCK);
    public static final DeferredHolder<net.minecraft.world.item.Item, BlockItem> TRAIN_DISPLAY_ITEM =
            ITEMS.registerSimpleBlockItem(TRAIN_DISPLAY_BLOCK);
    public static final DeferredHolder<net.minecraft.world.item.Item, BlockItem> STATION_DISPLAY_ITEM =
            ITEMS.registerSimpleBlockItem(STATION_DISPLAY_BLOCK);

    public static final DeferredHolder<SoundEvent, SoundEvent> DIESEL_START = registerSound("diesel_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> ELECTRIC_START = registerSound("electric_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> DIESEL_LOOP = registerSound("diesel_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> ELECTRIC_LOOP = registerSound("electric_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> STEAM_LOOP = registerSound("steam_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> STATION_ALERT = registerSound("station_alert");
    // VVVF / motor layers ported from CreateTrainControl (MIT, see licenses/).
    public static final DeferredHolder<SoundEvent, SoundEvent> MOTOR_1 = registerSound("motor_1");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOTOR_2 = registerSound("motor_2");
    public static final DeferredHolder<SoundEvent, SoundEvent> VVVF_1 = registerSound("vvvf_1");
    public static final DeferredHolder<SoundEvent, SoundEvent> VVVF_2 = registerSound("vvvf_2");
    public static final DeferredHolder<SoundEvent, SoundEvent> VVVF_3 = registerSound("vvvf_3");
    public static final DeferredHolder<SoundEvent, SoundEvent> VVVF_4 = registerSound("vvvf_4");
    public static final DeferredHolder<SoundEvent, SoundEvent> VVVF_5 = registerSound("vvvf_5");
    public static final DeferredHolder<SoundEvent, SoundEvent> VVVF_6 = registerSound("vvvf_6");
    public static final DeferredHolder<SoundEvent, SoundEvent> VVVF_7 = registerSound("vvvf_7");
    public static final DeferredHolder<SoundEvent, SoundEvent> VVVF_8 = registerSound("vvvf_8");
    // Zero-phase low-pass twins, crossfaded in when walls occlude the train.
    public static final DeferredHolder<SoundEvent, SoundEvent> VVVF_MUFFLED =
            registerSound("vvvf_muffled");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOTOR_MUFFLED =
            registerSound("motor_muffled");
    // Aerodynamic wind, faded in by speed on every powered train.
    public static final DeferredHolder<SoundEvent, SoundEvent> WIND_LOW =
            registerSound("wind_low");
    public static final DeferredHolder<SoundEvent, SoundEvent> WIND_HIGH =
            registerSound("wind_high");

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> CSTC_TAB =
            CREATIVE_TABS.register("main", () -> CreativeModeTab.builder(CreativeModeTab.Row.BOTTOM, 1)
                    .title(Component.translatable("itemGroup.cstc"))
                    .icon(() -> TRAIN_COMPUTER_ITEM.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        output.accept(TRAIN_COMPUTER_ITEM.get());
                        output.accept(ATP_MODULE_ITEM.get());
                        output.accept(TRAIN_DISPLAY_ITEM.get());
                        output.accept(STATION_DISPLAY_ITEM.get());
                    })
                    .build());

    public CSTCMod(IEventBus modEventBus, ModContainer container) {
        // Must run before anything else: see ClassPreloader for why every class is
        // touched during startup instead of on first gameplay use.
        ClassPreloader.preload();

        CSTCConfig.load();
        TrainProfileStore.load();

        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        SOUNDS.register(modEventBus);
        CREATIVE_TABS.register(modEventBus);

        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::buildCreativeTab);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);

        LOGGER.info("[CTCS] Train control mod loaded. ATP={}, HUD={}",
                CSTCConfig.atpEnabled, CSTCConfig.hudEnabled);
    }

    private static final java.util.Set<String> reportedFailures =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Logs the first failure of a subsystem once per session instead of every tick. */
    public static void reportFailure(String where, Throwable t) {
        if (reportedFailures.add(where))
            LOGGER.error("[CTCS] {} failed; that part is paused for this session", where, t);
    }

    /** Called from mixin code when one ATP tick throws. */
    public static void reportAtpFailure(Throwable t) {
        reportFailure("ATP tick", t);
    }

    private static DeferredHolder<SoundEvent, SoundEvent> registerSound(String name) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(MODID, name);
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(id));
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // Only the train computer is clickable on a train: it opens the per-train
        // tuning screen for the train it is assembled into. Screens stay inert.
        event.enqueueWork(() -> MovingInteractionBehaviour.REGISTRY.register(
                TRAIN_COMPUTER_BLOCK.get(), new com.cstc.block.TrainComputerInteractionBehaviour()));
    }

    private void buildCreativeTab(BuildCreativeModeTabContentsEvent event) {
        ResourceLocation tab = event.getTabKey().location();
        if ("minecraft".equals(tab.getNamespace())
                && ("redstone_blocks".equals(tab.getPath()) || "transportation".equals(tab.getPath()))) {
            event.accept(TRAIN_COMPUTER_ITEM.get());
            event.accept(ATP_MODULE_ITEM.get());
            event.accept(TRAIN_DISPLAY_ITEM.get());
            event.accept(STATION_DISPLAY_ITEM.get());
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        DebugLog.reset();
    }

    private void onServerStopping(ServerStoppingEvent event) {
        TrainProfileStore.save();
        // Never clobber an externally edited cstc.json with stale in-memory values.
        CSTCConfig.saveIfDirty();
    }
}
