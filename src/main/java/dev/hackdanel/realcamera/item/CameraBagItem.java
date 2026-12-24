package dev.hackdanel.realcamera.item;

import dev.hackdanel.realcamera.menu.CameraBagMenu;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;

/** Padded bag with 12 compartments for photo gear only. Can also be worn in the chest slot. */
public class CameraBagItem extends Item implements Equipable {
    public CameraBagItem(Properties properties) {
        super(properties);
    }

    @Override
    public EquipmentSlot getEquipmentSlot() {
        return EquipmentSlot.CHEST;
    }

    @Override
    public Holder<SoundEvent> getEquipSound() {
        return SoundEvents.ARMOR_EQUIP_LEATHER;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack bag = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            return swapWithEquipmentSlot(this, level, player, hand);
        }
        if (player instanceof ServerPlayer sp) {
            open(sp, CameraBagMenu.sourceOf(hand));
        }
        return InteractionResultHolder.sidedSuccess(bag, level.isClientSide);
    }

    /** Opens the bag in the given slot; source is one of CameraBagMenu.SOURCE_*. */
    public static void open(ServerPlayer player, int source) {
        ItemStack bag = sourceStack(player, source);
        if (!(bag.getItem() instanceof CameraBagItem)) return;
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new CameraBagMenu(id, inv, source), bag.getHoverName()),
                buf -> buf.writeVarInt(source));
    }

    /** Server side of the sneak + right-click on a worn bag (the client saw that the click did nothing else). */
    public static void openWorn(ServerPlayer player) {
        if (!player.isShiftKeyDown() || player.isSpectator()) return;
        if (player.containerMenu != player.inventoryMenu) return;
        if (!isWorn(player)) return;
        open(player, CameraBagMenu.SOURCE_CHEST);
    }

    public static boolean isWorn(Player player) {
        return player.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof CameraBagItem;
    }

    public static ItemStack sourceStack(Player player, int source) {
        return switch (source) {
            case CameraBagMenu.SOURCE_OFF -> player.getItemInHand(InteractionHand.OFF_HAND);
            case CameraBagMenu.SOURCE_CHEST -> player.getItemBySlot(EquipmentSlot.CHEST);
            default -> player.getItemInHand(InteractionHand.MAIN_HAND);
        };
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        ItemContainerContents contents = stack.getOrDefault(net.minecraft.core.component.DataComponents.CONTAINER,
                ItemContainerContents.EMPTY);
        long n = contents.nonEmptyStream().count();
        lines.add(Component.translatable("tooltip.realcamera.bag", n, CameraBagMenu.SLOTS).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("tooltip.realcamera.bag.wear").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Component.translatable("tooltip.realcamera.bag.open").withStyle(ChatFormatting.DARK_GRAY));
    }
}
