package com.shiningstage.create_shining_stage.camera;

import java.util.UUID;

import com.shiningstage.create_shining_stage.registry.ModBlocks;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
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
        // A disk preview may show the camera at its old position or with a stale range.
        // Leave lens control to the current snapshot or the live contraption in that case.
        if (placed != null && placed.getBlockState().is(ModBlocks.CAMERA.get())
            && !ClientCameraChunks.isPreview(new ChunkPos(placed.getBlockPos()).toLong()))
            return fromPlacedCamera(placed);

        if (cameraId != null) {
            var mounted = ContraptionEndpointIndex.camera(level, cameraId);
            return mounted == null ? null : fromMounted(mounted.entity(), mounted.info(), partialTick);
        }
        // Legacy bindings only carry the original world position.
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof AbstractContraptionEntity mounted) || entity.isRemoved()) continue;
            Contraption structure = mounted.getContraption();
            if (structure == null || structure.anchor == null) continue;
            var info = structure.getBlocks().get(originalPos.subtract(structure.anchor));
            if (info != null && info.state().is(ModBlocks.CAMERA.get()))
                return fromMounted(mounted, info, partialTick);
        }
        return null;
    }

    private static CameraPose fromMounted(AbstractContraptionEntity contraptionEntity,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo info,
            float partialTick) {
        BlockPos localPos = info.pos();
        Direction facing = info.state().getValue(CameraBlock.FACING);
        Vec3 localCenter = Vec3.atLowerCornerOf(localPos).add(0.5, 0.5, 0.5);
        Vec3 aperture = localCenter.add(Vec3.atLowerCornerOf(facing.getNormal()).scale(0.51));
        Vec3 position = contraptionEntity.toGlobalVector(aperture, partialTick);
        Vec3 forward = contraptionEntity.toGlobalVector(
            aperture.add(facing.getStepX(), facing.getStepY(), facing.getStepZ()), partialTick).subtract(position);
        Vec3 up = contraptionEntity.toGlobalVector(aperture.add(0, 1, 0), partialTick).subtract(position);
        int range = info.nbt() == null ? CameraRange.DEFAULT : CameraBlockEntity.readRange(info.nbt());
        return pose(position, forward, up, range);
    }

    private static CameraPose fromPlacedCamera(CameraBlockEntity camera) {
        Direction facing = camera.getBlockState().getValue(CameraBlock.FACING);
        Vec3 forward = Vec3.atLowerCornerOf(facing.getNormal());
        Vec3 aperture = Vec3.atCenterOf(camera.getBlockPos()).add(forward.scale(0.51));
        return pose(aperture, forward, new Vec3(0, 1, 0), camera.getRange());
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
