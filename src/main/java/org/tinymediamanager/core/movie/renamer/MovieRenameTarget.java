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
package org.tinymediamanager.core.movie.renamer;

import org.apache.commons.lang3.StringUtils;

/**
 * The record {@link MovieRenameTarget} holds the manually edited destination folder and video basename for a movie rename.
 *
 * @param destination   the destination folder relative to the movie data source
 * @param videoBasename the new video basename without extension
 * @author Manuel Laggner
 */
public record MovieRenameTarget(String destination, String videoBasename) {

    /**
     * Create a new rename target.
     *
     * @param destination   the destination folder relative to the movie data source
     * @param videoBasename the new video basename without extension
     */
    public MovieRenameTarget {
        destination = StringUtils.defaultString(destination).strip();
        videoBasename = StringUtils.defaultString(videoBasename).strip();
    }
}
