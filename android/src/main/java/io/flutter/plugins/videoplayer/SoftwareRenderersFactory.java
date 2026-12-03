// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

package io.flutter.plugins.videoplayer;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import java.util.ArrayList;
import java.util.List;

/**
 * Creates a {@link RenderersFactory} that prefers Android software video decoders over hardware
 * decoders to avoid SoC-specific MediaCodec color-format bugs (e.g. NV21/NV12 UV swap).
 */
@UnstableApi
public final class SoftwareRenderersFactory {
  private SoftwareRenderersFactory() {}

  /** Returns a {@link RenderersFactory} configured with a software-first video codec selector. */
  @NonNull
  public static RenderersFactory create(@NonNull Context context) {
    MediaCodecSelector selector =
        (mimeType, requiresSecureDecoder, requiresTunnelingDecoder) -> {
          List<MediaCodecInfo> allDecoders =
              MediaCodecSelector.DEFAULT.getDecoderInfos(
                  mimeType, requiresSecureDecoder, requiresTunnelingDecoder);
          if (!MimeTypes.isVideo(mimeType)) {
            return allDecoders;
          }
          List<MediaCodecInfo> softwareDecoders = new ArrayList<>();
          for (MediaCodecInfo info : allDecoders) {
            if (isSoftwareDecoder(info)) {
              softwareDecoders.add(info);
            }
          }
          return softwareDecoders.isEmpty() ? allDecoders : softwareDecoders;
        };
    return new DefaultRenderersFactory(context).setMediaCodecSelector(selector);
  }

  private static boolean isSoftwareDecoder(@NonNull MediaCodecInfo info) {
    return info.softwareOnly
        || info.name.startsWith("c2.android.")
        || info.name.startsWith("OMX.google.");
  }
}
