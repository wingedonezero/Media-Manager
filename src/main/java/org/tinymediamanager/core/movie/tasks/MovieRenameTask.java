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
package org.tinymediamanager.core.movie.tasks;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.tinymediamanager.core.ImageCache;
import org.tinymediamanager.core.Message;
import org.tinymediamanager.core.Message.MessageLevel;
import org.tinymediamanager.core.MessageManager;
import org.tinymediamanager.core.Settings;
import org.tinymediamanager.core.TmmResourceBundle;
import org.tinymediamanager.core.entities.MediaFile;
import org.tinymediamanager.core.movie.MovieModuleManager;
import org.tinymediamanager.core.movie.entities.Movie;
import org.tinymediamanager.core.movie.renamer.MovieRenameTarget;
import org.tinymediamanager.core.movie.renamer.MovieRenamer;
import org.tinymediamanager.core.movie.renamer.MovieRenamerProfile;
import org.tinymediamanager.core.threading.TmmThreadPool;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * The Class MovieRenameTask.
 * 
 * @author Manuel Laggner
 */
public class MovieRenameTask extends TmmThreadPool {
  private static final Logger       LOGGER = LoggerFactory.getLogger(MovieRenameTask.class);

  private final List<Movie>         moviesToRename;
  private final MovieRenamerProfile profile;
    private final MovieRenameTarget manualTarget;

  /**
   * Instantiates a new movie rename task.
   * 
   * @param moviesToRename
   *          a {@link Collection} of {@link Movie}s to rename
   * @param profile
   *          the {@link MovieRenamerProfile} to use for renaming
   */
  public MovieRenameTask(Collection<Movie> moviesToRename, MovieRenamerProfile profile) {
      this(moviesToRename, profile, null);
  }

    /**
     * Instantiates a new movie rename task for a single manually edited movie.
     *
     * @param movie   the {@link Movie} to rename
     * @param profile the {@link MovieRenamerProfile} to use for renaming
     * @param target  the manually edited target
     */
    public MovieRenameTask(Movie movie, MovieRenamerProfile profile, MovieRenameTarget target) {
        this(Collections.singletonList(movie), profile, target);
    }

    private MovieRenameTask(Collection<Movie> moviesToRename, MovieRenamerProfile profile, MovieRenameTarget target) {
    super(TmmResourceBundle.getString("movie.rename"));
    this.moviesToRename = new ArrayList<>(moviesToRename);
    // copy to make it immutable
    this.profile = new MovieRenamerProfile(profile);
    this.manualTarget = target;
    }

    @Override
    protected void doInBackground() {
    try {
      LOGGER.info("Renaming '{}' movies", moviesToRename.size());

      // take a snapshot of the folders before renaming, to be able to re-evaluate the MMD flag of affected movies afterwards
      Set<Path> touchedFolders = new LinkedHashSet<>();
      for (Movie movie : moviesToRename) {
        touchedFolders.add(movie.getPathNIO().toAbsolutePath());
      }

      initThreadPool(1, "rename");

      List<MediaFile> imageFiles = new ArrayList<>();

      // rename movies
      for (Movie movie : moviesToRename) {
        if (cancel) {
          break;
        }
        submitTask(new RenameMovieTask(movie, profile, manualTarget));
      }
        waitForCompletionOrCancel();

      if (cancel) {
        return;
      }

      for (Movie movie : moviesToRename) {
        touchedFolders.add(movie.getPathNIO().toAbsolutePath());
      }
      // re-check the MMD flag of all movies in the old AND new folders of the renamed movies
      MovieModuleManager.getInstance().getMovieList().reevaluateMMDForFolders(touchedFolders);

      for (Movie movie : moviesToRename) {
        imageFiles.addAll(movie.getMediaFiles().stream().filter(MediaFile::isGraphic).toList());
      }
      // re-build the image cache afterward in an own thread
      if (Settings.getInstance().isImageCache() && !imageFiles.isEmpty()) {
        imageFiles.forEach(ImageCache::cacheImageAsync);
      }

      LOGGER.info("Finished renaming movies - took {} ms", getRuntime());
    }
    catch (Exception e) {
      LOGGER.error("Could not rename movies - '{}'", e.getMessage());
      MessageManager.getInstance().pushMessage(new Message(MessageLevel.ERROR, "Settings.renamer", "message.renamer.threadcrashed"));
    }
  }

  /**
   * ThreadpoolWorker to work off ONE possible movie from root datasource directory
   * 
   * @author Myron Boyle
   */
  private static class RenameMovieTask implements Callable<Object> {
    private final Movie               movie;
    private final MovieRenamerProfile renamerProfile;
    private final MovieRenameTarget target;

      private RenameMovieTask(Movie movie, MovieRenamerProfile renamerProfile, MovieRenameTarget target) {
          this.renamerProfile = renamerProfile;
      this.movie = movie;
      this.target = target;
      }

      @Override
      public String call() {
      try {
        MovieRenamer.renameMovie(movie, renamerProfile, target);
      } catch (Exception e) {
          LOGGER.error("Could not rename movie '{}' - '{}'", movie.getTitle(), e.getMessage());
      }
          return movie.getTitle();
    }
  }

  @Override
  public void callback(Object obj) {
    publishState((String) obj, progressDone);
  }
}
