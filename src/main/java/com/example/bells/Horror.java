package com.example.bells;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

// No AI of its own: the level code moves it
public class Horror extends ZombieEntity {
    // What a walking monster is doing, and for how long
    int mode, timer;

    // You walk straight through all of these
    @Override
    public boolean isPushable() { return false; }

    @Override
    protected void pushAway(Entity entity) {}

    @Override
    public void pushAwayFrom(Entity entity) {}

    @Override
    public boolean canHit() { return false; }

    public Horror(EntityType<? extends ZombieEntity> type, World world) {
        super(type, world);
        setNoGravity(true);
    }

    @Override
    protected void initGoals() {}

    @Override
    protected boolean burnsInDaylight() { return false; }

    @Override
    protected boolean canConvertInWater() { return false; }

    @Override
    protected boolean isDisallowedInPeaceful() { return false; }

    @Override
    protected SoundEvent getAmbientSound() { return null; }

    @Override
    public boolean damage(DamageSource source, float amount) {
        return source.isOf(DamageTypes.GENERIC_KILL) && super.damage(source, amount);
    }

    public void face(Vec3d target) {
        float yaw = (float) Math.toDegrees(Math.atan2(target.z - getZ(), target.x - getX())) - 90f;
        setYaw(yaw);
        setBodyYaw(yaw);
        setHeadYaw(yaw);
    }

    // Returns the distance left
    public double glide(Vec3d target, double speed) {
        Vec3d way = target.subtract(getPos());
        double length = way.length();
        if (length > 0.1) {
            Vec3d step = way.multiply(Math.min(speed, length) / length);
            setPosition(getX() + step.x, getY() + step.y, getZ() + step.z);
            face(target);
        }
        return length;
    }
}
