package com.hollow;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public class HollowEntity extends Monster {
    private static final EntityDataAccessor<Integer> PHASE = SynchedEntityData.defineId(HollowEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ARMOR = SynchedEntityData.defineId(HollowEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> BLACK = SynchedEntityData.defineId(HollowEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> VICTIM = SynchedEntityData.defineId(HollowEntity.class, EntityDataSerializers.INT);

    private enum Move { NONE, COMBO, BLOCK, BOW, PEARL, MACE }
    private Move move = Move.NONE;
    private int moveTime, cooldown = 40, intro, execution;
    private Vec3 holdSpot = Vec3.ZERO;

    public HollowEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 30).add(Attributes.MOVEMENT_SPEED, 0.28)
            .add(Attributes.ATTACK_DAMAGE, 4).add(Attributes.FOLLOW_RANGE, 40)
            .add(Attributes.KNOCKBACK_RESISTANCE, 0.6);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, 1);
        builder.define(ARMOR, 0);
        builder.define(BLACK, false);
        builder.define(VICTIM, -1);
    }

    public int phase() { return entityData.get(PHASE); }
    public int armorStage() { return entityData.get(ARMOR); }
    public boolean blackArmor() { return entityData.get(BLACK); }
    public int victimId() { return entityData.get(VICTIM); }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2, true));
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 24));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, false));
    }

    private void hold(ItemStack main) {
        setItemSlot(EquipmentSlot.MAINHAND, main);
        setDropChance(EquipmentSlot.MAINHAND, 0);
    }

    private void sound(SoundEvent s) { playSound(s, 1.5F, 1.0F); }

    private void jumpAt(LivingEntity t, double power, double up) {
        Vec3 d = t.position().subtract(position()).multiply(1, 0, 1).normalize();
        setDeltaMovement(d.x * power, up, d.z * power);
        hurtMarked = true;
    }

    private void strike(LivingEntity t, float damage, double push, double range) {
        swing(InteractionHand.MAIN_HAND);
        if (distanceTo(t) > range) return;
        t.invulnerableTime = 0;
        if (t.hurt(damageSources().mobAttack(this), damage)) {
            t.knockback(push, getX() - t.getX(), getZ() - t.getZ());
            t.hurtMarked = true;
            sound(SoundEvents.PLAYER_ATTACK_STRONG);
        }
    }

    @Override
    public void aiStep() {
        updateSwingTime();
        super.aiStep();
        if (!(level() instanceof ServerLevel server)) return;
        if (getMainHandItem().isEmpty()) {
            hold(new ItemStack(Items.IRON_SWORD));
            setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            setDropChance(EquipmentSlot.OFFHAND, 0);
        }
        if (execution > 0) { tickExecution(server); return; }
        if (intro > 0) { tickIntro(server); return; }
        if (phase() == 2 && !blackArmor() && getHealth() <= 15) {
            entityData.set(BLACK, true);
            sound(SoundEvents.ARMOR_EQUIP_NETHERITE.value());
        }
        LivingEntity t = getTarget();
        if (t == null || !t.isAlive()) { endMove(); return; }
        if (move != Move.NONE) { tickMove(server, t); return; }
        if (t instanceof Player p && !p.isCreative() && !p.isSpectator() && p.getHealth() <= 10 && distanceTo(p) < 4) {
            startExecution(p);
            return;
        }
        if (--cooldown > 0) return;
        boolean rage = phase() == 2;
        Move[] choices;
        if (distanceTo(t) > 8) choices = rage ? new Move[]{Move.BOW, Move.PEARL} : new Move[]{Move.NONE};
        else choices = rage ? new Move[]{Move.COMBO, Move.COMBO, Move.BLOCK, Move.PEARL, Move.MACE}
                            : new Move[]{Move.COMBO, Move.BLOCK};
        move = choices[random.nextInt(choices.length)];
        moveTime = 0;
        cooldown = rage ? 30 : 60;
        if (move != Move.NONE) sound(SoundEvents.WARDEN_HEARTBEAT);
    }

    private void tickMove(ServerLevel server, LivingEntity t) {
        int time = ++moveTime;
        getLookControl().setLookAt(t, 30, 30);
        switch (move) {
            case COMBO -> {
                if (time == 1 || time == 20) jumpAt(t, 0.5, 0.42);
                if (time == 9 || time == 28) strike(t, 3, 0.3, 4);
                if (time >= 40) { strike(t, 4, 1.4, 4); endMove(); }
            }
            case BLOCK -> {
                if (time == 1) startUsingItem(InteractionHand.OFF_HAND);
                getNavigation().stop();
                if (time >= 40) endMove();
            }
            case BOW -> {
                if (time == 1) hold(new ItemStack(Items.BOW));
                getNavigation().stop();
                if (time == 20 || time == 35 || time == 50) {
                    Arrow arrow = new Arrow(server, this, new ItemStack(Items.ARROW), getMainHandItem());
                    double dx = t.getX() - getX(), dz = t.getZ() - getZ();
                    double dy = t.getY(0.33) - arrow.getY() + Math.sqrt(dx * dx + dz * dz) * 0.2;
                    arrow.shoot(dx, dy, dz, 1.7F, 3);
                    server.addFreshEntity(arrow);
                    sound(SoundEvents.ARROW_SHOOT);
                }
                if (time >= 55) endMove();
            }
            case PEARL -> {
                if (time == 5) {
                    ThrownEnderpearl pearl = new ThrownEnderpearl(server, this);
                    double dx = t.getX() - getX(), dz = t.getZ() - getZ();
                    pearl.shoot(dx, t.getY() - pearl.getY() + Math.sqrt(dx * dx + dz * dz) * 0.2, dz, 1.3F, 1);
                    server.addFreshEntity(pearl);
                    sound(SoundEvents.ENDER_PEARL_THROW);
                }
                if (time >= 30) endMove();
            }
            case MACE -> {
                if (time == 1) { hold(new ItemStack(Items.MACE)); jumpAt(t, 0.5, 1.1); }
                if (time == 14) jumpAt(t, 0.6, -0.9);
                if (time >= 22) {
                    strike(t, 8, 1.2, 4.5);
                    server.sendParticles(ParticleTypes.EXPLOSION, getX(), getY(), getZ(), 6, 1, 0.2, 1, 0);
                    sound(SoundEvents.MACE_SMASH_GROUND_HEAVY);
                    endMove();
                }
            }
            default -> endMove();
        }
    }

    private void endMove() {
        if (move == Move.NONE) return;
        move = Move.NONE;
        stopUsingItem();
        hold(new ItemStack(Items.IRON_SWORD));
    }

    private void startExecution(Player p) {
        endMove();
        stopUsingItem();
        execution = 52;
        entityData.set(VICTIM, p.getId());
        Vec3 d = p.position().subtract(position()).multiply(1, 0, 1).normalize();
        holdSpot = position().add(d.scale(1.2)).add(0, 0.4, 0);
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false));
        sound(SoundEvents.WARDEN_ROAR);
    }

    private void tickExecution(ServerLevel server) {
        execution--;
        getNavigation().stop();
        setDeltaMovement(Vec3.ZERO);
        if (!(server.getEntity(victimId()) instanceof ServerPlayer p) || !p.isAlive()) { stopExecution(); return; }
        getLookControl().setLookAt(p, 60, 60);
        if (execution > 16) {
            p.connection.teleport(holdSpot.x, holdSpot.y, holdSpot.z, p.getYRot(), p.getXRot());
        } else if (execution == 16) {
            swing(InteractionHand.MAIN_HAND);
            server.sendParticles(new DustParticleOptions(new Vector3f(0.5F, 0, 0), 1.5F),
                p.getX(), p.getY() + 1.2, p.getZ(), 80, 0.4, 0.5, 0.4, 0);
            p.removeEffect(MobEffects.DAMAGE_RESISTANCE);
            p.invulnerableTime = 0;
            p.hurt(damageSources().mobAttack(this), 1000);
        }
        if (execution == 0) stopExecution();
    }

    private void stopExecution() {
        execution = 0;
        cooldown = 40;
        entityData.set(VICTIM, -1);
    }

    private void tickIntro(ServerLevel server) {
        intro--;
        getNavigation().stop();
        setDeltaMovement(0, getDeltaMovement().y, 0);
        int stage = Math.min(4, (150 - intro) / 30);
        if (stage != armorStage()) {
            entityData.set(ARMOR, stage);
            swing(InteractionHand.MAIN_HAND);
            sound(SoundEvents.ARMOR_EQUIP_DIAMOND.value());
        }
        if (intro == 0) {
            LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(server);
            if (bolt != null) {
                bolt.moveTo(getX() + 4, getY(), getZ());
                bolt.setVisualOnly(true);
                server.addFreshEntity(bolt);
            }
        }
    }

    private void startPhaseTwo() {
        entityData.set(PHASE, 2);
        setHealth(getMaxHealth());
        getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.34);
        endMove();
        intro = 150;
        sound(SoundEvents.WITHER_SPAWN);
        for (Player p : level().players()) {
            if (distanceTo(p) > 40) continue;
            p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 100));
            p.displayClientMessage(Component.literal("\u00a74PHASE 2"), true);
        }
    }

    @Override
    public void die(DamageSource source) {
        if (!level().isClientSide && phase() == 1) {
            startPhaseTwo();
            return;
        }
        super.die(source);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if ((intro > 0 || execution > 0) && source.getEntity() != null) return false;
        return super.hurt(source, amount);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("HollowPhase", phase());
        tag.putBoolean("HollowBlack", blackArmor());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.getInt("HollowPhase") == 2) {
            entityData.set(PHASE, 2);
            entityData.set(ARMOR, 4);
            entityData.set(BLACK, tag.getBoolean("HollowBlack"));
        }
    }
}
