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

package org.opencastproject.transcription.persistence;

import static org.opencastproject.db.DBTestEnv.getDbSessionFactory;
import static org.opencastproject.db.DBTestEnv.newEntityManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.Date;
import java.util.List;

public class TranscriptionDatabaseTest {

  private TranscriptionDatabaseImpl database;

  private static final String MP_ID = "mp1";
  private static final String TRACK_ID = "track1";
  private static final String JOB_ID = "job1";
  private static final String STATUS = "status1";
  private static final long TRACK_DURATION = 60000;
  private static final String MP_ID2 = "mp2";
  private static final String TRACK_ID2 = "track2";
  private static final String JOB_ID2 = "job2";
  private static final String STATUS2 = "status2";
  private static final String MP_ID3 = "mp3";
  private static final String TRACK_ID3 = "track3";
  private static final String JOB_ID3 = "job3";
  private static final String PROVIDER = "Provider";
  private static final Date DATE_EXPECTED = null;
  private static final long PROVIDER_ID = 1;

  @BeforeEach
  public void setUp() throws Exception {
    database = new TranscriptionDatabaseImpl() {
      @Override
      public TranscriptionProviderControl findIdByProvider(String provider) {
        return new TranscriptionProviderControl(PROVIDER_ID, PROVIDER);
      }
    };
    database.setEntityManagerFactory(newEntityManagerFactory("org.opencastproject.transcription.persistence"));
    database.setDBSessionFactory(getDbSessionFactory());
    database.activate(null);
  }

  @AfterEach
  public void tearDown() throws SQLException {
  }

  @Test
  public void testStoreJobControl() throws Exception {
    long dt1 = System.currentTimeMillis();
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    long dt2 = System.currentTimeMillis();

    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(MP_ID, j.getMediaPackageId());
    Assertions.assertEquals(TRACK_ID, j.getTrackId());
    Assertions.assertEquals(STATUS, j.getStatus());
    Assertions.assertEquals(TRACK_DURATION, j.getTrackDuration());
    long created = j.getDateCreated().getTime();
    Assertions.assertTrue(dt1 <= created && created <= dt2);
  }

  @Test
  public void testFindByJob() throws Exception {
    long dt1 = System.currentTimeMillis();
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    long dt2 = System.currentTimeMillis();

    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(MP_ID, j.getMediaPackageId());
    Assertions.assertEquals(TRACK_ID, j.getTrackId());
    Assertions.assertEquals(STATUS, j.getStatus());
    long created = j.getDateCreated().getTime();
    Assertions.assertTrue(dt1 <= created && created <= dt2);
  }

  @Test
  public void testFindByMediaPackage() throws Exception {
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID, TRACK_ID2, JOB_ID2, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl("another_mp_id", "track3", "job3", STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);

    List<TranscriptionJobControl> list = database.findByMediaPackage(MP_ID);
    Assertions.assertEquals(2, list.size());
    Assertions.assertTrue(TRACK_ID.equals(list.get(0).getTrackId()) || TRACK_ID.equals(list.get(1).getTrackId()));
    Assertions.assertTrue(TRACK_ID2.equals(list.get(0).getTrackId()) || TRACK_ID2.equals(list.get(1).getTrackId()));
  }

  @Test
  public void testFindByOneStatus() throws Exception {
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID2, TRACK_ID2, JOB_ID2, STATUS2, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID3, TRACK_ID3, JOB_ID3, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);

    List<TranscriptionJobControl> list = database.findByStatus(STATUS);
    Assertions.assertEquals(2, list.size());
    Assertions.assertTrue(
        MP_ID.equals(list.get(0).getMediaPackageId()) || MP_ID.equals(list.get(1).getMediaPackageId()));
    Assertions.assertTrue(
        MP_ID3.equals(list.get(0).getMediaPackageId()) || MP_ID3.equals(list.get(1).getMediaPackageId()));
  }

  @Test
  public void testFindByManyStatus() throws Exception {
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID2, TRACK_ID2, JOB_ID2, STATUS2, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID3, TRACK_ID3, JOB_ID3, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);

    List<TranscriptionJobControl> list = database.findByStatus(STATUS, STATUS2);
    Assertions.assertEquals(3, list.size());
  }

  @Test
  public void testFindByMediaPackageTrackAndStatus() throws Exception {
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID2, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID, TRACK_ID2, JOB_ID3, STATUS2, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID2, TRACK_ID2, JOB_ID2, STATUS2, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    database.storeJobControl(MP_ID3, TRACK_ID3, JOB_ID3, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);

    List<TranscriptionJobControl> list = database.findByMediaPackageTrackAndStatus(MP_ID, TRACK_ID, STATUS);
    Assertions.assertEquals(2, list.size());
  }

  @Test
  public void testDeleteJobControl() throws Exception {
    long dt1 = System.currentTimeMillis();
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    long dt2 = System.currentTimeMillis();

    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(MP_ID, j.getMediaPackageId());
    Assertions.assertEquals(TRACK_ID, j.getTrackId());
    Assertions.assertEquals(STATUS, j.getStatus());
    long created = j.getDateCreated().getTime();
    Assertions.assertTrue(dt1 <= created && created <= dt2);

    database.deleteJobControl(JOB_ID);
    Assertions.assertNull(database.findByJob(JOB_ID));
  }

  @Test
  public void testUpdateJobControl() throws Exception {
    long dt1 = System.currentTimeMillis();
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);
    long dt2 = System.currentTimeMillis();

    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(MP_ID, j.getMediaPackageId());
    Assertions.assertEquals(TRACK_ID, j.getTrackId());
    Assertions.assertEquals(STATUS, j.getStatus());
    long created = j.getDateCreated().getTime();
    Assertions.assertTrue(dt1 <= created && created <= dt2);

    database.updateJobControl(JOB_ID, STATUS2);

    j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(MP_ID, j.getMediaPackageId());
    Assertions.assertEquals(TRACK_ID, j.getTrackId());
    Assertions.assertEquals(STATUS2, j.getStatus());
  }

  @Test
  public void testUpdateJobControlToTranscriptionComplete() throws Exception {
    database.storeJobControl(MP_ID, TRACK_ID, JOB_ID, STATUS, TRACK_DURATION, DATE_EXPECTED, PROVIDER);

    TranscriptionJobControl j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(MP_ID, j.getMediaPackageId());
    Assertions.assertEquals(TRACK_ID, j.getTrackId());
    Assertions.assertEquals(STATUS, j.getStatus());
    Assertions.assertNull(j.getDateCompleted());

    long dt1 = System.currentTimeMillis();
    database.updateJobControl(JOB_ID, TranscriptionJobControl.Status.TranscriptionComplete.name());
    long dt2 = System.currentTimeMillis();

    j = database.findByJob(JOB_ID);
    Assertions.assertNotNull(j);
    Assertions.assertEquals(MP_ID, j.getMediaPackageId());
    Assertions.assertEquals(TRACK_ID, j.getTrackId());
    Assertions.assertEquals(TranscriptionJobControl.Status.TranscriptionComplete.name(), j.getStatus());
    long completed = j.getDateCompleted().getTime();
    Assertions.assertTrue(dt1 <= completed && completed <= dt2);
  }

}
