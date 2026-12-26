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
package org.tinymediamanager.core.threading;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;
import org.tinymediamanager.core.movie.BasicMovieTest;
import org.tinymediamanager.core.threading.TmmTaskHandle.TaskState;
import org.tinymediamanager.core.threading.TmmTaskHandle.TaskType;

/**
 * The class {@link TmmTaskTest} verifies the lifecycle handling of {@link TmmTask}, especially that tasks which never run are properly finished so
 * that they do not linger in the task list forever.
 */
public class TmmTaskTest extends BasicMovieTest {

  /**
   * Tests that a task whose feature is disabled ends up in FINISHED state and informs its listeners, instead of staying QUEUED forever.
   */
  @Test
  public void featureDisabledTaskIsFinished() {
    List<TaskState> observedStates = new CopyOnWriteArrayList<>();

    TmmTask task = new TmmTask("feature disabled", 1, TaskType.BACKGROUND_TASK) {
      @Override
      public boolean isFeatureEnabled() {
        return false;
      }

      @Override
      protected void doInBackground() {
        throw new AssertionError("doInBackground must not be called when the feature is disabled");
      }
    };

    // tasks are put into the queue before they are executed - that is when the task list picks them up
    task.setState(TaskState.QUEUED);
    task.addListener(handle -> observedStates.add(handle.getState()));

    task.run();

    assertThat(task.getState()).isEqualTo(TaskState.FINISHED);
    assertThat(observedStates).contains(TaskState.FINISHED);
  }

  /**
   * Tests that a task which is cancelled before it is executed ends up in FINISHED state.
   */
  @Test
  public void cancelledTaskIsFinished() {
    TmmTask task = new TmmTask("cancelled", 1, TaskType.BACKGROUND_TASK) {
      @Override
      protected void doInBackground() {
        throw new AssertionError("doInBackground must not be called when the task is cancelled");
      }
    };

    task.setState(TaskState.QUEUED);
    task.cancel();

    task.run();

    assertThat(task.getState()).isEqualTo(TaskState.FINISHED);
  }

  /**
   * Tests that a normal task runs its work and ends up in FINISHED state.
   */
  @Test
  public void normalTaskIsFinished() {
    AtomicBoolean workDone = new AtomicBoolean(false);

    TmmTask task = new TmmTask("normal", 1, TaskType.BACKGROUND_TASK) {
      @Override
      protected void doInBackground() {
        workDone.set(true);
      }
    };

    task.setState(TaskState.QUEUED);
    task.run();

    assertThat(workDone).isTrue();
    assertThat(task.getState()).isEqualTo(TaskState.FINISHED);
  }
}
