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

import org.tinymediamanager.core.MediaFileType;
import org.tinymediamanager.core.RenamerPreviewContainer;
import org.tinymediamanager.core.RenamerPreviewContainer.MediaFileTypeContainer;
import org.tinymediamanager.core.movie.entities.Movie;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * The class {@link MovieRenamerPreview}. To create a preview of the movie renamer (dry run)
 * 
 * @author Manuel Laggner / Myron Boyle
 */
public class MovieRenamerPreview {

  private final MovieRenamerProfile     renamerProfile;
  private final Movie                   movie;
    private final MovieRenameTarget target;
  private final RenamerPreviewContainer container;

  public MovieRenamerPreview(Movie movie, MovieRenamerProfile renamerProfile) {
      this(movie, renamerProfile, null);
  }

    public MovieRenamerPreview(Movie movie, MovieRenamerProfile renamerProfile, MovieRenameTarget target) {
    this.renamerProfile = renamerProfile;
    this.movie = movie;
        this.target = target;
    this.container = new RenamerPreviewContainer(movie);
  }

  public RenamerPreviewContainer generatePreview() {
      // use the same planning as the manual rename dialog and the rename preflight
      MovieRenamePreflight.RenamePlan plan = MovieRenamePreflight.plan(movie, renamerProfile, target);
      container.newPath = plan.targetDir();
      if (container.newPath == null) {
          // invalid planning input - do not resolve paths, just fall back to the current movie folder
          container.newPath = movie.getPathNIO();
      }

      Map<MediaFileType, MediaFileTypeContainer> groupedFiles = new HashMap<>();
      for (MovieRenamePreflight.PlannedFile file : plan.files()) {
          MediaFileTypeContainer files = groupedFiles.computeIfAbsent(file.type(), type -> new MediaFileTypeContainer());
          files.oldFiles.add(toRelativePath(container.getOldPath(), file.source()));
          files.newFiles.add(toRelativePath(container.getNewPath(), file.target()));
      }
      for (MediaFileType type : MediaFileType.values()) {
          MediaFileTypeContainer files = groupedFiles.get(type);
          if (files != null && !files.oldFiles.isEmpty()) {
              container.addFile(files);
          }
      }

    // check for dupes on all new MFs
    Map<String, MediaFileTypeContainer> duplicates = new HashMap<>();
    for (MediaFileTypeContainer files : container.getFiles()) {
      for (String rel : files.newFiles) {
        if (duplicates.containsKey(rel)) {
          // we have a dupe
          files.duped = true;
          MediaFileTypeContainer other = duplicates.get(rel);
          other.duped = true;
          // also set on container/movie level
          container.renamerProblems = true;
        }
        else {
          duplicates.put(rel, files);
        }
      }
    }
    duplicates.clear();

    return container;
  }

    private static String toRelativePath(Path base, Path path) {
        if (base == null || path == null) {
            return "";
        }
        try {
            return base.relativize(path).toString();
        } catch (IllegalArgumentException e) {
            return path.toString();
    }
  }
}
