package com.shiningstage.create_shining_stage.camera;

import java.util.UUID;

import com.shiningstage.create_shining_stage.compat.sable.SableCompat;
import com.shiningstage.create_shining_stage.registry.ModBlocks;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Resolves loaded camera sources, including cameras captured by Create contraptions. */
public final class ClientCameraSources {

    private ClientCameraSources() {
    }

    /** Resolves an identity-bound camera, or a legacy camera at its original position. */
    @Nullable
    public static CameraPose resolve(ClientLevel level, BlockPos originalPos, @Nullable UUID cameraId,
                                     float partialTick) {
        CameraBlockEntity placed = cameraId == null
            ? level.hasChunkAt(originalPos) && level.getBlockEntity(originalPos) instanceof CameraBlockEntity camera
                ? camera : null
            : CameraBlockEntity.find(level, cameraId);
        if (placed != null && placed.getBlockState().is(ModBlocks.CAMERA.get())) {
            CameraPose pose = fromPlacedCamera(level, placed, partialTick);
            if (pose != null) return pose;
        }

        if (cameraId != null) {
            var mounted = ContraptionEndpointIndex.camera(level, cameraId);
            return mounted == null ? null : fromMounted(level, mounted.entity(), mounted.info(), partialTick);
        }
        // Legacy bindings only carry the original world position.
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof AbstractContraptionEntity mounted) || entity.isRemoved()) continue;
            Contraption structure = mounted.getContraption();
            if (structure == null || structure.anchor == null) continue;
            var info = structure.getBlocks().get(originalPos.subtract(structure.anchor));
            if (info != null && info.state().is(ModBlocks.CAMERA.get()))
                return fromMounted(level, mounted, info, partialTick);
        }
        return null;
    }

    private static CameraPose fromMounted(ClientLevel level, AbstractContraptionEntity contraptionEntity,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo info,
            float partialTick) {
        BlockPos localPos = info.pos();
        Direction facing = info.state().getValue(CameraBlock.FACING);
        Vec3 localCenter = Vec3.atLowerCornerOf(localPos).add(0.5, 0.5, 0.5);
        Vec3 aperture = localCenter.add(Vec3.atLowerCornerOf(facing.getNormal()).scale(0.51));
        Vec3 position = mountedPoint(level, contraptionEntity, aperture, partialTick);
        Vec3 forward = mountedPoint(level, contraptionEntity,
            aperture.add(facing.getStepX(), facing.getStepY(), facing.getStepZ()), partialTick).subtract(position);
        Vec3 up = mountedPoint(level, contraptionEntity, aperture.add(0, 1, 0), partialTick).subtract(position);
        int range = info.nbt() == null ? CameraRange.DEFAULT : CameraBlockEntity.readRange(info.nbt());
        return pose(position, forward, up, range);
    }

    @Nullable
    private static CameraPose fromPlacedCamera(ClientLevel level, CameraBlockEntity camera, float partialTick) {
        BlockPos pos = camera.getBlockPos();
        Direction facing = camera.getBlockState().getValue(CameraBlock.FACING);
        Vec3 center = Vec3.atCenterOf(pos);
        Vec3 aperture = center.add(Vec3.atLowerCornerOf(facing.getNormal()).scale(0.51));
        Vec3 position = SableCompat.toRenderWorldPosition(level, pos, aperture, partialTick);
        Vec3 forward = SableCompat.toRenderWorldPosition(level, pos,
            aperture.add(facing.getStepX(), facing.getStepY(), facing.getStepZ()), partialTick).subtract(position);
        Vec3 up = SableCompat.toRenderWorldPosition(level, pos, aperture.add(0, 1, 0), partialTick).subtract(position);
        return pose(position, forward, up, camera.getRange());
    }

    private static Vec3 mountedPoint(ClientLevel level, AbstractContraptionEntity entity, Vec3 localPoint,
                                     float partialTick) {
        Vec3 plotPoint = entity.toGlobalVector(localPoint, partialTick);
        return SableCompat.toRenderWorldPosition(level, entity.blockPosition(), plotPoint, partialTick);
    }

    private static CameraPose pose(Vec3 position, Vec3 forward, Vec3 up, int range) {
        Vector3f f = new Vector3f((float) forward.x, (float) forward.y, (float) forward.z).normalize();
        Vector3f u = new Vector3f((float) up.x, (float) up.y, (float) up.z).normalize();
        Vector3f right = new Vector3f(f).cross(u).normalize();
        u = new Vector3f(right).cross(f).normalize();
        Matrix3f basis = new Matrix3f().setColumn(0, right).setColumn(1, u).setColumn(2, new Vector3f(f).negate());
        return new CameraPose(position, new Quaternionf().setFromUnnormalized(basis), range);
    }

    public record CameraPose(Vec3 position, Quaternionf orientation, int range) {
    }
}
