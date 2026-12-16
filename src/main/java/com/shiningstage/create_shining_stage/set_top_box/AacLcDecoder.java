package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.SplittableRandom;

import net.sourceforge.jaad.aac.AACDecoderConfig;
import net.sourceforge.jaad.aac.SampleBuffer;
import net.sourceforge.jaad.aac.filterbank.FilterBank;
import net.sourceforge.jaad.aac.huffman.HCB;
import net.sourceforge.jaad.aac.syntax.BitStream;
import net.sourceforge.jaad.aac.syntax.CPE;
import net.sourceforge.jaad.aac.syntax.Element;
import net.sourceforge.jaad.aac.syntax.ICStream;
import net.sourceforge.jaad.aac.syntax.SyntacticElements;

/**
 * JAAD in JCodec 0.2.5 multiplies the PNS generator by an even constant until
 * it reaches zero. Normalizing that zero-energy band produces NaNs which then
 * poison the inverse transform and its overlap into the next frame. Reconstruct
 * the affected spectral bands between parsing and synthesis, before filtering.
 */
final class AacLcDecoder {
    private final BitStream bits = new BitStream();
    private final SyntacticElements syntax;
    private final FilterBank filters;
    private final Element[] elements;
    private final int channels;
    private final SplittableRandom noise = new SplittableRandom(0x1f2e3d4c);
    private final ICStream[] streams;

    AacLcDecoder(byte[] config) throws IOException {
        var info = AACDecoderConfig.parseMP4DecoderSpecificInfo(config);
        channels = info.getChannelConfiguration().getChannelCount();
        if (channels < 1 || channels > 2 || info.isSmallFrameUsed())
            throw new IOException("Expected mono or stereo AAC-LC");
        streams = new ICStream[channels];
        syntax = new SyntacticElements(info);
        filters = new FilterBank(false, channels);
        // The bundled version reuses the element array, but exposes no accessor.
        elements = (Element[]) field(syntax, "elements");
    }

    private static Object field(Object owner, String name) throws IOException {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            if (!field.trySetAccessible()) throw new IOException("Inaccessible JAAD field: " + name);
            return field.get(owner);
        } catch (ReflectiveOperationException unavailable) {
            throw new IOException("Unsupported JAAD version", unavailable);
        }
    }

    void decodeFrame(byte[] frame, SampleBuffer output) throws IOException {
        bits.setData(frame);
        syntax.startNewFrame();
        syntax.decode(bits);
        if (streams[0] == null) {
            if (elements[0] instanceof CPE pair && channels == 2) {
                streams[0] = pair.getLeftChannel();
                streams[1] = pair.getRightChannel();
            } else {
                // JAAD's single channel element class is package-private.
                for (int i = 0; i < channels; i++) {
                    if (elements[i] == null) throw new IOException("Missing AAC channel");
                    streams[i] = (ICStream) field(elements[i], "ics");
                }
            }
        }
        reconstructNoise(streams[0], null);
        if (channels == 2) reconstructNoise(streams[1], elements[0] instanceof CPE pair ? pair : null);
        syntax.process(filters);
        syntax.sendToOutput(output);
    }

    private void reconstructNoise(ICStream stream, CPE rightOf) throws IOException {
        var info = stream.getInfo();
        int[] offsets = info.getSWBOffsets();
        int[] books = stream.getSfbCB();
        float[] spectrum = stream.getInvQuantData();
        int base = 0, index = 0;
        for (int group = 0; group < info.getWindowGroupCount(); group++) {
            int windows = info.getWindowGroupLength(group);
            for (int band = 0; band < info.getMaxSFB(); band++, index++) {
                if (books[index] != HCB.NOISE_HCB) continue;
                boolean correlated = rightOf != null && rightOf.isCommonWindow() && rightOf.isMSMaskPresent()
                    && rightOf.isMSUsed(index) && streams[0].getSfbCB()[index] == HCB.NOISE_HCB;
                float[] left = correlated ? streams[0].getInvQuantData() : null;
                for (int w = 0; w < windows; w++) {
                    int from = base + w * 128 + offsets[band];
                    int to = base + w * 128 + offsets[band + 1];
                    double energy = 0;
                    for (int i = from; i < to; i++) {
                        float value = correlated ? left[i] : (float) noise.nextDouble(-1, 1);
                        spectrum[i] = value;
                        energy += (double) value * value;
                    }
                    double scale = energy > 0 ? Math.abs(stream.getScaleFactors()[index]) / Math.sqrt(energy) : 0;
                    for (int i = from; i < to; i++) spectrum[i] *= scale;
                }
            }
            base += windows * 128;
        }
    }
}
