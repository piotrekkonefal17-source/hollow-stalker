package com.hollow.client;

import com.hollow.HollowEntity;
import com.hollow.HollowMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

public class HollowRenderer extends HumanoidMobRenderer<HollowEntity, PlayerModel<HollowEntity>> {
    static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(HollowMod.ID, "textures/entity/" + name + ".png");
    }

    public HollowRenderer(EntityRendererProvider.Context context) {
        super(context, new Model(context), 0.6F);
        addLayer(new ArmorLayer(this, new HumanoidModel<>(context.bakeLayer(HollowClient.ARMOR))));
    }

    @Override
    public ResourceLocation getTextureLocation(HollowEntity entity) { return texture("boss"); }

    @Override
    protected void scale(HollowEntity entity, PoseStack pose, float partialTick) { pose.scale(1.1F, 1.1F, 1.1F); }

    @Override
    public void render(HollowEntity entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        model.rightArmPose = entity.getMainHandItem().is(net.minecraft.world.item.Items.BOW)
            ? HumanoidModel.ArmPose.BOW_AND_ARROW : HumanoidModel.ArmPose.ITEM;
        model.leftArmPose = entity.isUsingItem() ? HumanoidModel.ArmPose.BLOCK : HumanoidModel.ArmPose.ITEM;
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }

    private static class Model extends PlayerModel<HollowEntity> {
        Model(EntityRendererProvider.Context context) {
            super(context.bakeLayer(ModelLayers.PLAYER), false);
        }

        @Override
        public void setupAnim(HollowEntity e, float swing, float amount, float age, float headYaw, float headPitch) {
            super.setupAnim(e, swing, amount, age, headYaw, headPitch);
            head.zRot = (float) Math.sin(age * 0.06F) * 0.15F + (age % 80 < 5 ? 0.6F : 0);
            if (e.victimId() >= 0) {
                leftArm.xRot = -1.65F;
                rightArm.xRot = -1.7F;
            }
            hat.copyFrom(head);
            leftSleeve.copyFrom(leftArm);
            rightSleeve.copyFrom(rightArm);
        }
    }

    private static class ArmorLayer extends RenderLayer<HollowEntity, PlayerModel<HollowEntity>> {
        private final HumanoidModel<HollowEntity> armor;

        ArmorLayer(RenderLayerParent<HollowEntity, PlayerModel<HollowEntity>> parent, HumanoidModel<HollowEntity> armor) {
            super(parent);
            this.armor = armor;
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, HollowEntity e, float swing, float amount,
                           float partialTick, float age, float headYaw, float headPitch) {
            if (e.armorStage() == 0) return;
            getParentModel().copyPropertiesTo(armor);
            armor.hat.visible = false;
            String name = (e.blackArmor() ? "netherite" : "diamond") + e.armorStage();
            VertexConsumer buffer = buffers.getBuffer(RenderType.entityCutoutNoCull(texture(name)));
            armor.renderToBuffer(pose, buffer, light, OverlayTexture.NO_OVERLAY);
        }
    }
}
