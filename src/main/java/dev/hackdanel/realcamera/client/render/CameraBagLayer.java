package dev.hackdanel.realcamera.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.hackdanel.realcamera.RealCamera;
import dev.hackdanel.realcamera.item.CameraBagItem;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.model.IQuadTransformer;

/** The camera bag worn in the chest slot, drawn as a small 3D backpack on the player's back. */
public final class CameraBagLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final ModelResourceLocation MODEL = ModelResourceLocation.standalone(
            RealCamera.id("item/camera_bag_worn"));
    private static final Map<BakedModel, float[]> bounds = new WeakHashMap<>();
    /** Top of the bag below the neck (player pixels). */
    private static final float TOP = 2f / 16;

    public CameraBagLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @SuppressWarnings("unchecked")
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            var renderer = event.getSkin(skin);
            if (renderer instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer pr) {
                pr.addLayer(new CameraBagLayer(pr));
            }
        }
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                       float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        ItemStack stack = player.getItemBySlot(EquipmentSlot.CHEST);
        if (!(stack.getItem() instanceof CameraBagItem) || player.isInvisible()) return;
        var manager = Minecraft.getInstance().getModelManager();
        BakedModel model = manager.getModel(MODEL);
        if (model == manager.getMissingModel()) return;
        float[] b = bounds(model, stack);
        float h = b[3] - b[2];
        pose.pushPose();
        getParentModel().body.translateAndRotate(pose);
        // body model space: y down, front towards -z, back surface at z = +2 px (no chestplate under the bag)
        float back = 2f / 16;
        pose.translate(0, TOP + h, back + 0.25f / 16);
        // upright (pose y is down) and the bag's front (-z) turned to the player's back (+z)
        pose.mulPose(Axis.ZP.rotationDegrees(180));
        pose.mulPose(Axis.YP.rotationDegrees(180));
        // put the bottom-centre of the inner face at the pivot, then undo the item renderer's -0.5
        pose.translate(0.5f - (b[0] + b[1]) / 2, 0.5f - b[2], 0.5f - b[4]);
        Minecraft.getInstance().getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffers, light,
                OverlayTexture.NO_OVERLAY, model);
        pose.popPose();
    }

    /**
     * Extent of the worn bag model in item model coordinates: {xMin, xMax, yMin, yMax, zMax}.
     * zMax is the inner face that touches the player's back.
     */
    private static float[] bounds(BakedModel model, ItemStack stack) {
        return bounds.computeIfAbsent(model, k -> {
            float[] b = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            RandomSource rand = RandomSource.create(42);
            for (BakedModel pass : k.getRenderPasses(stack, false)) {
                for (int d = 0; d <= Direction.values().length; d++) {
                    Direction side = d < Direction.values().length ? Direction.values()[d] : null;
                    for (BakedQuad q : pass.getQuads(null, side, rand)) {
                        int[] v = q.getVertices();
                        for (int i = 0; i < 4; i++) {
                            int o = i * IQuadTransformer.STRIDE + IQuadTransformer.POSITION;
                            float x = Float.intBitsToFloat(v[o]), y = Float.intBitsToFloat(v[o + 1]);
                            b[0] = Math.min(b[0], x);
                            b[1] = Math.max(b[1], x);
                            b[2] = Math.min(b[2], y);
                            b[3] = Math.max(b[3], y);
                            b[4] = Math.max(b[4], Float.intBitsToFloat(v[o + 2]));
                        }
                    }
                }
            }
            return b[0] > b[1] ? new float[] {0, 1, 0, 1, 1} : b;
        });
    }
}
