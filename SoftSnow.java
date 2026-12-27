package com.softsnow;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

@Mod("softsnow")
public class SoftSnow {
    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, "softsnow");
    public static final RegistryObject<Item> GLOBE =
            ITEMS.register("snow_globe", () -> new Globe(new Item.Properties().stacksTo(1)));
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("softsnow", "main"), () -> "2", "2"::equals, "2"::equals);

    public SoftSnow() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(GLOBE);
        });
        CHANNEL.registerMessage(0, State.class, State::write, State::read, State::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    private static class Globe extends Item {
        Globe(Properties properties) {
            super(properties);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            if (level.isClientSide) {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientSide.openWinterMenu());
            }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
        }
    }

    // состояние, которое сервер шлёт всем игрокам
    public record State(boolean winter, int strength, boolean fog) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeBoolean(winter);
            buffer.writeInt(strength);
            buffer.writeBoolean(fog);
        }

        static State read(FriendlyByteBuf buffer) {
            return new State(buffer.readBoolean(), buffer.readInt(), buffer.readBoolean());
        }

        void handle(Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> ClientSide.accept(this));
            context.get().setPacketHandled(true);
        }
    }

    static void sync(Winter data) {
        CHANNEL.send(PacketDistributor.ALL.noArg(), new State(data.winter, data.strength, data.fog));
    }

    @Mod.EventBusSubscriber(modid = "softsnow")
    public static class Events {
        @SubscribeEvent
        public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            Winter data = Winter.get(player.server.overworld());
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new State(data.winter, data.strength, data.fog));
        }

        @SubscribeEvent
        public static void onCommands(RegisterCommandsEvent event) {
            event.getDispatcher().register(Commands.literal("softsnow")
                // на выделенном сервере только для операторов
                .requires(s -> !s.getServer().isDedicatedServer() || s.hasPermission(2))
                .then(Commands.literal("light").executes(c -> change(c.getSource(), "Лёгкий снег", d -> d.snow(1))))
                .then(Commands.literal("on").executes(c -> change(c.getSource(), "Снег включён", d -> d.snow(2))))
                .then(Commands.literal("storm").executes(c -> change(c.getSource(), "Буран!", d -> d.snow(3))))
                .then(Commands.literal("off").executes(c -> change(c.getSource(), "Снег выключен", d -> d.snow(0))))
                .then(Commands.literal("melt").executes(c -> change(c.getSource(), "Зима выключена, снег тает", d -> d.winter(false))))
                .then(Commands.literal("winter")
                    .then(Commands.literal("on").executes(c -> change(c.getSource(), "Зима включена", d -> d.winter(true))))
                    .then(Commands.literal("off").executes(c -> change(c.getSource(), "Зима выключена", d -> d.winter(false)))))
                .then(Commands.literal("fog")
                    .then(Commands.literal("on").executes(c -> change(c.getSource(), "Туман включён", d -> d.fog = true)))
                    .then(Commands.literal("off").executes(c -> change(c.getSource(), "Туман выключен", d -> d.fog = false))))
                .then(Commands.literal("time")
                    .then(Commands.literal("morning").executes(c -> time(c.getSource(), 1000)))
                    .then(Commands.literal("noon").executes(c -> time(c.getSource(), 6000)))
                    .then(Commands.literal("evening").executes(c -> time(c.getSource(), 12500)))
                    .then(Commands.literal("night").executes(c -> time(c.getSource(), 18000)))));
        }

        private static int change(CommandSourceStack source, String text, Consumer<Winter> action) {
            Winter data = Winter.get(source.getServer().overworld());
            action.accept(data);
            data.setDirty();
            sync(data);
            source.sendSuccess(() -> Component.literal(text), false);
            return 1;
        }

        private static int time(CommandSourceStack source, int ticks) {
            ServerLevel level = source.getServer().overworld();
            level.setDayTime(level.getDayTime() / 24000 * 24000 + ticks);
            return 1;
        }
    }
}
