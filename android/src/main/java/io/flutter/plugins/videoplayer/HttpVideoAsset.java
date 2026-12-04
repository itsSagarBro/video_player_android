// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

package io.flutter.plugins.videoplayer;

import android.content.Context;
import android.util.Base64;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.annotation.VisibleForTesting;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager;
import androidx.media3.exoplayer.drm.FrameworkMediaDrm;
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

final class HttpVideoAsset extends VideoAsset {
  private static final String CLEARKEY_HEADER = "X-CineVista-ClearKey";
  private static final String SOFTWARE_DECODER_HEADER = "X-CineVista-SoftwareDecoder";

  @NonNull private final StreamingFormat streamingFormat;
  @NonNull private final Map<String, String> httpHeaders;
  @Nullable private final String userAgent;
  @Nullable private final String clearKeyPair;
  private final boolean useSoftwareDecoder;

  HttpVideoAsset(
      @Nullable String assetUrl,
      @NonNull StreamingFormat streamingFormat,
      @NonNull Map<String, String> httpHeaders,
      @Nullable String userAgent) {
    super(assetUrl);
    this.streamingFormat = streamingFormat;
    Map<String, String> cleanHeaders = new HashMap<>(httpHeaders);
    String extractedClearKey = extractHeaderCaseInsensitive(cleanHeaders, CLEARKEY_HEADER);
    String extractedSoftwareDecoder =
        extractHeaderCaseInsensitive(cleanHeaders, SOFTWARE_DECODER_HEADER);
    this.httpHeaders = cleanHeaders;
    this.clearKeyPair = extractedClearKey;
    this.useSoftwareDecoder = "true".equalsIgnoreCase(extractedSoftwareDecoder);
    this.userAgent = userAgent;
  }

  @Nullable
  private static String extractHeaderCaseInsensitive(
      @NonNull Map<String, String> headers, @NonNull String targetKey) {
    String value = headers.remove(targetKey);
    if (value != null) {
      return value;
    }
    for (String key : new HashMap<>(headers).keySet()) {
      if (targetKey.equalsIgnoreCase(key)) {
        return headers.remove(key);
      }
    }
    return null;
  }

  @Override
  public boolean useSoftwareDecoder() {
    return useSoftwareDecoder;
  }

  @NonNull
  @Override
  public MediaItem getMediaItem() {
    MediaItem.Builder builder = new MediaItem.Builder().setUri(assetUrl);
    String mimeType = null;
    switch (streamingFormat) {
      case SMOOTH:
        mimeType = MimeTypes.APPLICATION_SS;
        break;
      case DYNAMIC_ADAPTIVE:
        mimeType = MimeTypes.APPLICATION_MPD;
        break;
      case HTTP_LIVE:
        mimeType = MimeTypes.APPLICATION_M3U8;
        break;
    }
    if (mimeType != null) {
      builder.setMimeType(mimeType);
    }
    return builder.build();
  }

  @NonNull
  @Override
  public MediaSource.Factory getMediaSourceFactory(@NonNull Context context) {
    return getMediaSourceFactory(context, new DefaultHttpDataSource.Factory());
  }

  /**
   * Returns a configured media source factory, starting at the provided factory.
   *
   * <p>This method is provided for ease of testing without making real HTTP calls.
   *
   * @param context application context.
   * @param initialFactory initial factory, to be configured.
   * @return configured factory, or {@code null} if not needed for this asset type.
   */
  @OptIn(markerClass = UnstableApi.class)
  @VisibleForTesting
  MediaSource.Factory getMediaSourceFactory(
      Context context, DefaultHttpDataSource.Factory initialFactory) {
    unstableUpdateDataSourceFactory(initialFactory, httpHeaders, userAgent);
    DataSource.Factory dataSourceFactory = new DefaultDataSource.Factory(context, initialFactory);
    DefaultMediaSourceFactory mediaSourceFactory =
        new DefaultMediaSourceFactory(context).setDataSourceFactory(dataSourceFactory);

    if (clearKeyPair != null && !clearKeyPair.trim().isEmpty()) {
      DefaultDrmSessionManager drmSessionManager = buildClearKeyDrmSessionManager(clearKeyPair);
      if (drmSessionManager != null) {
        mediaSourceFactory.setDrmSessionManagerProvider(mediaItem -> drmSessionManager);
      }
    }

    return mediaSourceFactory;
  }

  @OptIn(markerClass = UnstableApi.class)
  @Nullable
  private static DefaultDrmSessionManager buildClearKeyDrmSessionManager(
      @NonNull String kidKeyPairs) {
    StringBuilder keysJson = new StringBuilder();
    int validCount = 0;
    for (String entry : kidKeyPairs.trim().split(",")) {
      String[] parts = entry.trim().split(":");
      if (parts.length != 2) {
        continue;
      }
      byte[] kidBytes = hexToBytes(parts[0].trim());
      byte[] keyBytes = hexToBytes(parts[1].trim());
      if (kidBytes == null || keyBytes == null) {
        continue;
      }
      String kidB64 =
          Base64.encodeToString(kidBytes, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
      String keyB64 =
          Base64.encodeToString(keyBytes, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
      if (validCount > 0) {
        keysJson.append(",");
      }
      keysJson
          .append("{\"kty\":\"oct\",\"k\":\"")
          .append(keyB64)
          .append("\",\"kid\":\"")
          .append(kidB64)
          .append("\"}");
      validCount++;
    }
    if (validCount == 0) {
      return null;
    }

    String clearKeyJson = "{\"keys\":[" + keysJson + "],\"type\":\"temporary\"}";

    LocalMediaDrmCallback drmCallback =
        new LocalMediaDrmCallback(clearKeyJson.getBytes(StandardCharsets.UTF_8));
    return new DefaultDrmSessionManager.Builder()
        .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
        .build(drmCallback);
  }

  @Nullable
  private static byte[] hexToBytes(@NonNull String hex) {
    int len = hex.length();
    if (len == 0 || len % 2 != 0) {
      return null;
    }
    byte[] data = new byte[len / 2];
    for (int i = 0; i < len; i += 2) {
      int hi = Character.digit(hex.charAt(i), 16);
      int lo = Character.digit(hex.charAt(i + 1), 16);
      if (hi == -1 || lo == -1) {
        return null;
      }
      data[i / 2] = (byte) ((hi << 4) + lo);
    }
    return data;
  }

  // TODO: Migrate to stable API, see https://github.com/flutter/flutter/issues/147039.
  @OptIn(markerClass = UnstableApi.class)
  private static void unstableUpdateDataSourceFactory(
      @NonNull DefaultHttpDataSource.Factory factory,
      @NonNull Map<String, String> httpHeaders,
      @Nullable String userAgent) {
    factory.setUserAgent(userAgent).setAllowCrossProtocolRedirects(true);
    if (!httpHeaders.isEmpty()) {
      factory.setDefaultRequestProperties(httpHeaders);
    }
  }
}
