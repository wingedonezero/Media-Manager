/*
 * Copyright 2012 - 2026 Manuel Laggner
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.tinymediamanager.ui.dialogs;

import org.junit.Test;
import org.tinymediamanager.scraper.entities.MediaArtwork.MediaArtworkType;

import static org.assertj.core.api.Assertions.assertThat;

public class ImageChooserDialogTest {

    @Test
    public void testTvShowArtworkTypeMapping() {
        assertThat(ImageChooserDialog.getTvShowArtworkType(MediaArtworkType.SEASON_POSTER)).isEqualTo(MediaArtworkType.POSTER);
        assertThat(ImageChooserDialog.getTvShowArtworkType(MediaArtworkType.SEASON_FANART)).isEqualTo(MediaArtworkType.BACKGROUND);
        assertThat(ImageChooserDialog.getTvShowArtworkType(MediaArtworkType.SEASON_BANNER)).isEqualTo(MediaArtworkType.BANNER);
        assertThat(ImageChooserDialog.getTvShowArtworkType(MediaArtworkType.SEASON_THUMB)).isEqualTo(MediaArtworkType.THUMB);
    }

    @Test
    public void testTvShowArtworkTypeMappingForOtherTypes() {
        assertThat(ImageChooserDialog.getTvShowArtworkType(null)).isNull();
        assertThat(ImageChooserDialog.getTvShowArtworkType(MediaArtworkType.POSTER)).isNull();
        assertThat(ImageChooserDialog.getTvShowArtworkType(MediaArtworkType.BACKGROUND)).isNull();
        assertThat(ImageChooserDialog.getTvShowArtworkType(MediaArtworkType.THUMB)).isNull();
    }
}
