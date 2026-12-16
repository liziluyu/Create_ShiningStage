package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;
import java.nio.ByteBuffer;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Guid.GUID;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import org.jcodec.containers.mp4.MP4Packet;

/**
 * Synchronous Microsoft H.264 decoder MFT. All COM calls, including release, run on
 * one dedicated platform thread. Only compressed access units cross this boundary.
 */
final class MediaFoundationDecoder implements AvcDecoder {
    private interface MfPlat extends StdCallLibrary {
        MfPlat INSTANCE = Native.load("mfplat", MfPlat.class);
        int MFStartup(int version, int flags);
        int MFShutdown();
        int MFCreateMediaType(PointerByReference result);
        int MFCreateSample(PointerByReference result);
        int MFCreateAlignedMemoryBuffer(int length, int alignment, PointerByReference result);
    }

    private static final GUID H264_DECODER = new GUID("62CE7E72-4C71-4D20-B15D-452831A87D9D");
    private static final GUID TRANSFORM = new GUID("BF94C121-5B05-4E6F-8000-BA598961414D");
    private static final GUID MAJOR_TYPE = new GUID("48EBA18E-F8C9-4687-BF11-0A74C9F96A8F");
    private static final GUID SUBTYPE = new GUID("F7E34C9A-42E8-4714-B74B-CB29D72C35E5");
    private static final GUID FRAME_SIZE = new GUID("1652C33D-D6B2-4012-B834-72030849A37D");
    private static final GUID FRAME_RATE = new GUID("C459A2E8-3D2C-4E44-B132-FEE5156C7BB0");
    private static final GUID STRIDE = new GUID("644B4E48-1E02-4516-B0EB-C01CA9D49AC6");
    private static final GUID VIDEO = new GUID("73646976-0000-0010-8000-00AA00389B71");
    private static final GUID H264 = new GUID("34363248-0000-0010-8000-00AA00389B71");
    private static final GUID NV12 = new GUID("3231564E-0000-0010-8000-00AA00389B71");
    private static final int NEED_INPUT = 0xC00D6D72, FORMAT_CHANGE = 0xC00D6D61;
    private static final int PTR = Native.POINTER_SIZE;
    private final Mp4Video input;
    private Pointer transform;
    private boolean initialized, started, draining, providesSamples;
    private int capacity, alignment, stride, rows;
    private byte[] pixels;

    MediaFoundationDecoder(Mp4Video input) throws IOException {
        this.input = input;
        boolean opened = false;
        try {
            check(Ole32.INSTANCE.CoInitializeEx(null, 0).intValue()); // COINIT_MULTITHREADED
            initialized = true;
            check(MfPlat.INSTANCE.MFStartup(0x20070, 1)); // MFSTARTUP_LITE
            started = true;
            PointerByReference ref = new PointerByReference();
            check(Ole32.INSTANCE.CoCreateInstance(H264_DECODER, null, 1, TRANSFORM, ref).intValue());
            transform = ref.getValue();
            configureInput();
            configureOutput();
            message(0x10000000); // BEGIN_STREAMING
            message(0x10000003); // START_OF_STREAM
            opened = true;
        } finally {
            if (!opened) close();
        }
    }

    // ABI slots follow mfobjects.h and mftransform.h, including the three IUnknown methods.
    private static int call(Pointer object, int slot, Object... params) {
        Pointer address = object.getPointer(0).getPointer((long) slot * PTR);
        Object[] args = new Object[params.length + 1];
        args[0] = object;
        System.arraycopy(params, 0, args, 1, params.length);
        return Function.getFunction(address, Function.ALT_CONVENTION).invokeInt(args);
    }

    private static void check(int hr) throws IOException {
        if (hr < 0) throw new IOException("Media Foundation HRESULT 0x" + Integer.toHexString(hr));
    }

    private static void release(Pointer object) {
        if (object != null) call(object, 2);
    }

    private void message(int kind) throws IOException {
        check(call(transform, 23, kind, Pointer.NULL));
    }

    private void configureInput() throws IOException {
        PointerByReference ref = new PointerByReference();
        check(MfPlat.INSTANCE.MFCreateMediaType(ref));
        Pointer type = ref.getValue();
        try {
            check(call(type, 24, MAJOR_TYPE, VIDEO)); // IMFAttributes::SetGUID
            check(call(type, 24, SUBTYPE, H264));
            check(call(type, 22, FRAME_SIZE, ((long) input.width << 32) | input.height));
            long rate = Math.max(1, Math.round(input.frameRate * 1000));
            check(call(type, 22, FRAME_RATE, (rate << 32) | 1000L));
            check(call(transform, 15, 0, type, 0)); // SetInputType
        } finally {
            release(type);
        }
    }

    private void configureOutput() throws IOException {
        for (int i = 0; i < 32; i++) {
            PointerByReference ref = new PointerByReference();
            check(call(transform, 14, 0, i, ref)); // GetOutputAvailableType
            Pointer type = ref.getValue();
            try {
                GUID format = new GUID();
                check(call(type, 10, SUBTYPE, format));
                if (!format.equals(NV12)) continue;
                check(call(transform, 16, 0, type, 0)); // SetOutputType
                LongByReference size = new LongByReference();
                check(call(type, 8, FRAME_SIZE, size));
                int width = (int) (size.getValue() >>> 32);
                rows = (int) size.getValue();
                IntByReference pitch = new IntByReference();
                stride = call(type, 7, STRIDE, pitch) < 0 ? width : pitch.getValue();
                if (width < input.width || width > input.codedWidth || stride < width || stride > 8192
                    || rows < input.height || rows > input.codedHeight || ((stride | rows) & 1) != 0)
                    throw new IOException("Unsupported NV12 output layout");
                try (Memory info = new Memory(12)) { // MFT_OUTPUT_STREAM_INFO
                    check(call(transform, 7, 0, info));
                    providesSamples = (info.getInt(0) & 0x100) != 0;
                    capacity = Math.max(info.getInt(4), stride * rows * 3 / 2);
                    alignment = info.getInt(8);
                    if (capacity > 64 * 1024 * 1024) throw new IOException("Oversized output sample");
                }
                pixels = new byte[stride * rows * 3 / 2];
                return;
            } finally {
                release(type);
            }
        }
        throw new IOException("NV12 unavailable");
    }

    private static Pointer sample(int size, int alignment, ByteBuffer compressed) throws IOException {
        PointerByReference ref = new PointerByReference();
        check(MfPlat.INSTANCE.MFCreateAlignedMemoryBuffer(size, alignment, ref));
        Pointer buffer = ref.getValue();
        try {
            if (compressed != null) {
                check(call(buffer, 3, ref, null, null)); // Lock
                try {
                    ref.getValue().getByteBuffer(0, size).put(compressed);
                } finally {
                    check(call(buffer, 4)); // Unlock
                }
                check(call(buffer, 6, size)); // SetCurrentLength
            }
            check(MfPlat.INSTANCE.MFCreateSample(ref));
            Pointer sample = ref.getValue();
            int result = call(sample, 42, buffer); // AddBuffer
            if (result < 0) release(sample);
            check(result);
            return sample;
        } finally {
            release(buffer);
        }
    }

    private void submit(MP4Packet packet) throws IOException {
        ByteBuffer data = packet.getData();
        Pointer sample = sample(data.remaining(), 0, data);
        try {
            check(call(sample, 36, Math.round(packet.getPtsD() * 10_000_000))); // SetSampleTime
            check(call(sample, 38, Math.max(1L, Math.round(packet.getDurationD() * 10_000_000))));
            check(call(transform, 24, 0, sample, 0)); // ProcessInput
        } finally {
            release(sample);
        }
    }

    @Override public YuvFrame read() throws IOException {
        // MFT_OUTPUT_DATA_BUFFER consists of DWORD, pointer, DWORD, pointer, naturally aligned.
        try (Memory output = new Memory(4L * PTR)) {
            int changes = 0;
            while (true) {
                output.clear();
                Pointer supplied = providesSamples ? null : sample(capacity, alignment, null);
                output.setPointer(PTR, supplied);
                int hr;
                try {
                    hr = call(transform, 25, 0, 1, output, new IntByReference()); // ProcessOutput
                    if (hr >= 0) {
                        Pointer result = output.getPointer(PTR);
                        if (result == null) throw new IOException("Missing output sample");
                        return readPixels(result);
                    }
                } finally {
                    release(output.getPointer(3L * PTR)); // pEvents, if any
                    if (providesSamples) release(output.getPointer(PTR));
                    else release(supplied);
                }
                if (hr == FORMAT_CHANGE && ++changes <= 4) {
                    configureOutput();
                    continue;
                }
                if (hr != NEED_INPUT) check(hr);
                if (draining) return null;
                MP4Packet packet = input.next();
                if (packet == null) {
                    message(0x10000002); // END_OF_STREAM
                    message(1); // DRAIN
                    draining = true;
                } else submit(packet);
            }
        }
    }

    private YuvFrame readPixels(Pointer sample) throws IOException {
        LongByReference timestamp = new LongByReference();
        check(call(sample, 35, timestamp)); // GetSampleTime
        PointerByReference ref = new PointerByReference();
        check(call(sample, 41, ref)); // ConvertToContiguousBuffer
        Pointer buffer = ref.getValue();
        try {
            IntByReference length = new IntByReference();
            check(call(buffer, 3, ref, null, length));
            try {
                if (length.getValue() < pixels.length) throw new IOException("Short NV12 frame");
                ref.getValue().read(0, pixels, 0, pixels.length);
            } finally {
                check(call(buffer, 4));
            }
        } finally {
            release(buffer);
        }
        return new YuvFrame(timestamp.getValue() / 10000, input.width, input.height,
            stride, 0, 0, pixels, pixels, pixels, stride * rows);
    }

    @Override public void close() {
        release(transform);
        transform = null;
        try {
            if (started) MfPlat.INSTANCE.MFShutdown();
        } finally {
            if (initialized) Ole32.INSTANCE.CoUninitialize();
        }
        started = initialized = false;
    }
}
