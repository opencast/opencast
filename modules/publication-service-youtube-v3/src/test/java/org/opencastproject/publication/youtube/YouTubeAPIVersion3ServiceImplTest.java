/*
 * Licensed to The Apereo Foundation under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional
 * information regarding copyright ownership.
 *
 *
 * The Apereo Foundation licenses this file to you under the Educational
 * Community License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License
 * at:
 *
 *   http://opensource.org/licenses/ecl2.txt
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the
 * License for the specific language governing permissions and limitations under
 * the License.
 *
 */

package org.opencastproject.publication.youtube;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

import java.util.Locale;

/**
 * {@link YouTubeAPIVersion3ServiceImpl} wraps a concrete, non-mockable {@link com.google.api.services.youtube.YouTube}
 * client with no test seam, so most of its methods can only be exercised indirectly (see
 * {@link YouTubeV3PublicationServiceImplTest}). The privacy-status parsing in
 * {@link YouTubeAPIVersion3ServiceImpl#createPlaylistWithPrivacyStatus} is the exception: it runs before the
 * YouTube client is ever touched, so its locale sensitivity can be tested directly without initializing the service.
 */
public class YouTubeAPIVersion3ServiceImplTest {

  @Test
  public void testCreatePlaylistWithPrivacyStatusParsesUnderTurkishLocale() throws Exception {
    final Locale original = Locale.getDefault();
    Locale.setDefault(new Locale("tr", "TR"));
    try {
      final YouTubeAPIVersion3ServiceImpl impl = new YouTubeAPIVersion3ServiceImpl();
      for (final String privacyStatus : new String[] { "public", "unlisted", "private" }) {
        try {
          impl.createPlaylistWithPrivacyStatus("title", "description", privacyStatus);
          fail("Expected a NullPointerException since the service was never initialized");
        } catch (NullPointerException expected) {
          // privacyStatus parsed correctly against Locale.ROOT; the NPE comes from the uninitialized
          // YouTube client, not from PrivacyStatus.valueOf() failing under the Turkish locale.
        }
      }
    } finally {
      Locale.setDefault(original);
    }
  }

}
