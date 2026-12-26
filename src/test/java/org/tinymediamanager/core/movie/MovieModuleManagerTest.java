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
package org.tinymediamanager.core.movie;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Collections;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.tinymediamanager.core.MediaFileType;
import org.tinymediamanager.core.TmmModuleManager;
import org.tinymediamanager.core.entities.MediaFile;
import org.tinymediamanager.core.movie.entities.Movie;

/**
 * The class {@link MovieModuleManagerTest} verifies the database handling of the movie module, especially that removed movies are not resurrected by
 * late saves of still running tasks.
 */
public class MovieModuleManagerTest extends BasicMovieTest {

  @Before
  public void setup() throws Exception {
    super.setup();

    TmmModuleManager.getInstance().startUp();
    MovieModuleManager.getInstance().startUp();
  }

  @After
  public void tearDownModuleManager() throws Exception {
    MovieModuleManager.getInstance().shutDown();
    TmmModuleManager.getInstance().shutDown();
  }

  /**
   * Tests that a movie which is part of the movie list is written to the database.
   */
  @Test
  public void savesMoviesOfTheMovieList() {
    Movie movie = addMovie("Regular Movie");

    movie.saveToDb();
    MovieModuleManager.getInstance().flushPendingChanges();

    assertThat(MovieModuleManager.getInstance().getMovieJsonFromDB(movie)).isNotBlank();
  }

  /**
   * Tests that a removed movie is gone from the database.
   */
  @Test
  public void removesMoviesFromTheDatabase() {
    Movie movie = addMovie("Removed Movie");
    movie.saveToDb();
    MovieModuleManager.getInstance().flushPendingChanges();

    getMovieList().removeMovies(Collections.singletonList(movie));

    assertThat(MovieModuleManager.getInstance().getMovieJsonFromDB(movie)).isEmpty();
  }

  /**
   * Tests that a late save of a movie which has been removed in the meantime (e.g. by a still running task) does not resurrect it in the database.
   */
  @Test
  public void lateSaveDoesNotResurrectRemovedMovie() {
    Movie movie = addMovie("Incoming Movie");
    movie.saveToDb();
    MovieModuleManager.getInstance().flushPendingChanges();
    assertThat(MovieModuleManager.getInstance().getMovieJsonFromDB(movie)).isNotBlank();

    getMovieList().removeMovies(Collections.singletonList(movie));

    // simulate a task which is still running and saves the movie after it has been removed
    movie.saveToDb();
    MovieModuleManager.getInstance().flushPendingChanges();

    assertThat(MovieModuleManager.getInstance().getMovieJsonFromDB(movie)).isEmpty();
  }

  /**
   * Tests that even a direct call of the module manager does not persist a movie which has been removed from the movie list.
   */
  @Test
  public void directPersistDoesNotResurrectRemovedMovie() {
    Movie movie = addMovie("Directly Persisted Movie");
    movie.saveToDb();
    MovieModuleManager.getInstance().flushPendingChanges();

    getMovieList().removeMovies(Collections.singletonList(movie));

    MovieModuleManager.getInstance().persistMovie(movie);
    MovieModuleManager.getInstance().flushPendingChanges();

    assertThat(MovieModuleManager.getInstance().getMovieJsonFromDB(movie)).isEmpty();
  }

  private MovieList getMovieList() {
    return MovieModuleManager.getInstance().getMovieList();
  }

  private Movie addMovie(String title) {
    Path datasource = getWorkFolder().resolve(title);

    Movie movie = new Movie();
    movie.setTitle(title);
    movie.setDataSource(datasource.toAbsolutePath().toString());
    movie.setPath(datasource.resolve(title).toAbsolutePath().toString());

    MediaFile mf = new MediaFile();
    mf.setType(MediaFileType.VIDEO);
    mf.setPath(movie.getPath());
    mf.setFilename(title + ".mkv");
    movie.addToMediaFiles(mf);

    getMovieList().addMovie(movie);

    return movie;
  }
}
