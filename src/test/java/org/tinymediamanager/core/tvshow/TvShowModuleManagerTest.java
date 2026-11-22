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
package org.tinymediamanager.core.tvshow;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.tinymediamanager.core.MediaFileType;
import org.tinymediamanager.core.TmmModuleManager;
import org.tinymediamanager.core.entities.MediaFile;
import org.tinymediamanager.core.tvshow.entities.TvShow;
import org.tinymediamanager.core.tvshow.entities.TvShowEpisode;
import org.tinymediamanager.core.tvshow.entities.TvShowSeason;
import org.tinymediamanager.scraper.entities.MediaEpisodeGroup;
import org.tinymediamanager.scraper.entities.MediaEpisodeNumber;

/**
 * The class {@link TvShowModuleManagerTest} verifies the database handling of the TV show module, especially that removed shows, seasons and episodes
 * are not resurrected by late saves of still running tasks.
 */
public class TvShowModuleManagerTest extends BasicTvShowTest {

  @Before
  public void setup() throws Exception {
    super.setup();

    TmmModuleManager.getInstance().startUp();
    TvShowModuleManager.getInstance().startUp();
  }

  @After
  public void tearDownModuleManager() throws Exception {
    TvShowModuleManager.getInstance().shutDown();
    TmmModuleManager.getInstance().shutDown();
  }

  /**
   * Tests that a show with its seasons and episodes which is part of the TV show list is written to the database.
   */
  @Test
  public void savesShowsWithSeasonsAndEpisodes() {
    TvShow tvShow = addShow("Regular Show", 2);
    saveAll(tvShow);

    assertThat(showJson(tvShow)).isNotBlank();
    assertThat(seasonJson(firstSeason(tvShow))).isNotBlank();
    assertThat(episodeJson(firstEpisode(tvShow))).isNotBlank();
  }

  /**
   * Tests that a removed TV show is gone from the database along with all its seasons and episodes.
   */
  @Test
  public void removesShowWithSeasonsAndEpisodesFromTheDatabase() {
    TvShow tvShow = addShow("Removed Show", 1);
    saveAll(tvShow);
    TvShowSeason season = firstSeason(tvShow);
    TvShowEpisode episode = firstEpisode(tvShow);

    getTvShowList().removeTvShow(tvShow);

    assertThat(showJson(tvShow)).isEmpty();
    assertThat(seasonJson(season)).isNullOrEmpty();
    assertThat(episodeJson(episode)).isNullOrEmpty();
  }

  /**
   * Tests that late saves of a show which has been removed in the meantime (e.g. by still running tasks) do not resurrect show, season or episode in
   * the database.
   */
  @Test
  public void lateSavesDoNotResurrectRemovedShow() {
    TvShow tvShow = addShow("Incoming Show", 1);
    saveAll(tvShow);
    TvShowSeason season = firstSeason(tvShow);
    TvShowEpisode episode = firstEpisode(tvShow);
    assertThat(episodeJson(episode)).isNotBlank();

    getTvShowList().removeTvShow(tvShow);

    // simulate tasks which are still running and save the entities after they have been removed
    episode.saveToDb();
    season.saveToDb();
    tvShow.saveToDb();
    TvShowModuleManager.getInstance().flushPendingChanges();

    assertThat(showJson(tvShow)).isEmpty();
    assertThat(seasonJson(season)).isNullOrEmpty();
    assertThat(episodeJson(episode)).isNullOrEmpty();
  }

  /**
   * Tests that a late save does not resurrect a single episode which has been removed from a still living TV show.
   */
  @Test
  public void lateSaveDoesNotResurrectRemovedEpisode() {
    TvShow tvShow = addShow("Single Episode Show", 2);
    saveAll(tvShow);
    TvShowEpisode doomed = firstEpisode(tvShow);
    assertThat(episodeJson(doomed)).isNotBlank();

    tvShow.removeEpisode(doomed);

    // simulate a task which is still running and saves the episode after it has been removed
    doomed.saveToDb();
    TvShowModuleManager.getInstance().flushPendingChanges();

    assertThat(episodeJson(doomed)).isNullOrEmpty();
    // the surviving episode is untouched
    assertThat(episodeJson(firstEpisode(tvShow))).isNotBlank();
  }

  /**
   * Tests that even direct calls of the module manager do not persist entities which have been removed from the TV show list.
   */
  @Test
  public void directPersistDoesNotResurrectRemovedEntities() {
    TvShow tvShow = addShow("Directly Persisted Show", 1);
    saveAll(tvShow);
    TvShowSeason season = firstSeason(tvShow);
    TvShowEpisode episode = firstEpisode(tvShow);

    getTvShowList().removeTvShow(tvShow);

    TvShowModuleManager.getInstance().persistTvShow(tvShow);
    TvShowModuleManager.getInstance().persistSeason(season);
    TvShowModuleManager.getInstance().persistEpisode(episode);
    TvShowModuleManager.getInstance().flushPendingChanges();

    assertThat(showJson(tvShow)).isEmpty();
    assertThat(seasonJson(season)).isNullOrEmpty();
    assertThat(episodeJson(episode)).isNullOrEmpty();
  }

  private TvShowList getTvShowList() {
    return TvShowModuleManager.getInstance().getTvShowList();
  }

  private void saveAll(TvShow tvShow) {
    // the show itself cascades to its seasons, the episodes need to be saved separately
    tvShow.saveToDb();
    for (TvShowEpisode episode : tvShow.getEpisodes()) {
      episode.saveToDb();
    }
    TvShowModuleManager.getInstance().flushPendingChanges();
  }

  private String showJson(TvShow tvShow) {
    return TvShowModuleManager.getInstance().getTvShowJsonFromDB(tvShow, false);
  }

  private String seasonJson(TvShowSeason season) {
    return TvShowModuleManager.getInstance().getSeasonJsonFromDB(season);
  }

  private String episodeJson(TvShowEpisode episode) {
    return TvShowModuleManager.getInstance().getEpisodeJsonFromDB(episode);
  }

  private TvShowSeason firstSeason(TvShow tvShow) {
    return tvShow.getSeasons().get(0);
  }

  private TvShowEpisode firstEpisode(TvShow tvShow) {
    return tvShow.getEpisodes().get(0);
  }

  private TvShow addShow(String title, int episodeCount) {
    Path datasource = getWorkFolder().resolve(title);

    TvShow tvShow = new TvShow();
    tvShow.setTitle(title);
    tvShow.setDataSource(datasource.toAbsolutePath().toString());
    tvShow.setPath(datasource.resolve(title).toAbsolutePath().toString());

    for (int i = 1; i <= episodeCount; i++) {
      TvShowEpisode episode = new TvShowEpisode();
      episode.setTvShow(tvShow);
      episode.setTitle("Episode " + i);
      episode.setPath(tvShow.getPath());
      episode.setEpisode(new MediaEpisodeNumber(MediaEpisodeGroup.DEFAULT_AIRED, 1, i));

      MediaFile mf = new MediaFile();
      mf.setType(MediaFileType.VIDEO);
      mf.setPath(episode.getPath());
      mf.setFilename(String.format("episode-%02d.mkv", i));
      episode.addToMediaFiles(mf);

      tvShow.addEpisode(episode);
    }

    getTvShowList().addTvShow(tvShow);

    return tvShow;
  }
}
