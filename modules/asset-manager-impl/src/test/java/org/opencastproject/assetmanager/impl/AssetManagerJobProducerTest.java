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

package org.opencastproject.assetmanager.impl;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.opencastproject.job.api.Job;
import org.opencastproject.job.api.JobImpl;
import org.opencastproject.serviceregistry.api.ServiceRegistry;
import org.opencastproject.serviceregistry.api.ServiceRegistryException;
import org.opencastproject.util.NotFoundException;

import org.easymock.EasyMock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;


public class AssetManagerJobProducerTest
    extends AssetManagerTestBase {

  private AssetManagerJobProducer tsamjp = null;
  private ServiceRegistry sr = null;

  @BeforeEach
  public void setup() throws Exception {
    super.setUp();

    tsamjp = new AssetManagerJobProducer();
    tsamjp.setOrganizationDirectoryService(null);
    tsamjp.setUserDirectoryService(null);
    tsamjp.setSecurityService(null);

    sr = EasyMock.createMock(ServiceRegistry.class);

    tsamjp.setAssetManager(am);
    tsamjp.setServiceRegistry(sr);
  }

  @Test
  public void testById() throws ServiceRegistryException {
    String[] mp = createAndAddMediaPackagesSimple(1, 2, 2, Optional.empty());

    createIdExpectation(mp[0]);
    EasyMock.replay(sr);

    tsamjp.moveById(mp[0], REMOTE_STORE_1_ID);

    EasyMock.verify(sr);
  }

  @Test
  public void testInternalById() throws ServiceRegistryException {
    String[] mp = createAndAddMediaPackagesSimple(2, 2, 2, Optional.empty());
    // Because this is the internal check, this is an id-and-version check since
    // it's the terminal phase (ie, post process())
    createIdAndVersionExpectation(mp[1], 0, 2);
    EasyMock.replay(sr);

    Assertions.assertEquals("{\"OK\":2}",
            tsamjp.internalMoveById(mp[0], REMOTE_STORE_1_ID), "Both versions should move");
    Assertions.assertEquals("{\"OK\":2}",
            tsamjp.internalMoveById(mp[1], REMOTE_STORE_1_ID), "Both versions should move");
  }

  @Test
  public void testProcessById() throws ServiceRegistryException {
    String[] mp = createAndAddMediaPackagesSimple(2, 2, 2, Optional.empty());
    //This is checking the logic of process(), so we need to have terminal phase jobs
    List<Job> jobs = createIdAndVersionExpectation(mp[1], 0, 2);
    EasyMock.replay(sr);

    for (Job j : jobs) {
      Assertions.assertEquals("OK", tsamjp.process(j));
    }
  }

  @Test
  public void testByIdAndVersion() throws ServiceRegistryException {
    String[] mp = createAndAddMediaPackagesSimple(1, 2, 2, Optional.empty());
    //This is a terminal query, so we need terminal expectations
    createIdAndVersionExpectation(mp[0], 1, 2);
    EasyMock.replay(sr);

    tsamjp.moveByIdAndVersion(VersionImpl.mk(1L), mp[0], REMOTE_STORE_1_ID);

    EasyMock.verify(sr);
  }

  @Test
  public void testInternalByIdAndVersion() throws NotFoundException, ServiceRegistryException {
    String[] mp = createAndAddMediaPackagesSimple(2, 2, 2, Optional.empty());
    //This is a terminal query, so we need terminal expectations
    createIdAndVersionExpectation(mp[1], 1, 1);
    EasyMock.replay(sr);

    Assertions.assertEquals("OK",
            tsamjp.internalMoveByIdAndVersion(new VersionImpl(1L), mp[1], REMOTE_STORE_1_ID),
            "Only one version should move");
    EasyMock.verify(sr);
  }

  @Test
  public void testProcessByIdAndVersion() throws NotFoundException, ServiceRegistryException {
    String[] mp = createAndAddMediaPackagesSimple(2, 2, 2, Optional.empty());
    //This is a terminal query, so we need terminal expectations;
    List<Job> jobs = createIdAndVersionExpectation(mp[1], 1, 1);
    EasyMock.replay(sr);

    for (Job j : jobs) {
      Assertions.assertEquals("OK", tsamjp.process(j));
    }
  }

  @Test
  public void testNotFoundInternalByIdAndVersion() {
    assertThrows(NotFoundException.class, () -> {
      EasyMock.replay(sr);
      Assertions.assertEquals("1",
          tsamjp.internalMoveByIdAndVersion(new VersionImpl(5L), "fake", REMOTE_STORE_1_ID),
          "Only one version should move");
    });
  }

  @Test
  public void testByDate() throws ServiceRegistryException {
    String[] mp = createAndAddMediaPackagesSimple(1, 2, 2, Optional.empty());
    Date start = new Date(-10000L);
    Date end = new Date(new Date().getTime() + 10000L);
    //Non terminal query, non terminal expectations
    createDateExpectation(start, end);
    EasyMock.replay(sr);

    tsamjp.moveByDate(start, end, REMOTE_STORE_1_ID);

    EasyMock.verify(sr);
  }

  @Test
  public void testInternalByDate() throws ServiceRegistryException, InterruptedException {
    Date start = new Date();
    Thread.sleep(1);
    Date before = new Date();
    Thread.sleep(1);
    String[] mp = createAndAddMediaPackagesSimple(2, 2, 2, Optional.empty());
    Thread.sleep(1);
    Date after = new Date();
    //Non terminal query, but internal test so we create terminal expectations
    createIdAndDateExpectation(mp[0], before ,after);
    createIdAndDateExpectation(mp[1], before ,after);

    EasyMock.replay(sr);

    Assertions.assertEquals("0",
            tsamjp.internalMoveByDate(start, before, REMOTE_STORE_1_ID),
            "No versions exist between the start and before test values");
    Assertions.assertEquals("2",
            tsamjp.internalMoveByDate(before, after, REMOTE_STORE_1_ID),
            "All versions should move in 2 jobs containing one mediapackage each");
    Assertions.assertEquals("0",
            tsamjp.internalMoveByDate(after, new Date(), REMOTE_STORE_1_ID), "No versions exist after the end date");
    Assertions.assertEquals("{\"OK\":2}",
            tsamjp.internalMoveByIdAndDate(mp[0], before, after, REMOTE_STORE_1_ID),
            "Both versions of " + mp[0] + " should move");
    Assertions.assertEquals("{\"OK\":2}",
            tsamjp.internalMoveByIdAndDate(mp[1], before, after, REMOTE_STORE_1_ID),
            "Both versions of " + mp[1] + " should move");

    EasyMock.verify(sr);
  }

  @Test
  public void testProcessByDate() throws NotFoundException, ServiceRegistryException {
    Date start = new Date();
    String[] mps = createAndAddMediaPackagesSimple(2, 2, 2, Optional.empty());
    Date after = new Date();
    //Non terminal query, but internal test so we create terminal expectations
    List<Job> jobs = createDateTriggerJob(mps, 2);
    EasyMock.replay(sr);

    for (Job j : jobs) {
      Assertions.assertEquals("OK", tsamjp.process(j));
    }
    EasyMock.verify(sr);
  }

  @Test
  public void testByDateAndId() throws ServiceRegistryException {
    String[] mp = createAndAddMediaPackagesSimple(1, 2, 2, Optional.empty());
    Date start = new Date(-10000L);
    Date end = new Date(new Date().getTime() + 10000L);
    //Non terminal query, non terminal expectations
    createIdAndDateExpectation(mp[0], start, end);
    EasyMock.replay(sr);

    tsamjp.moveByIdAndDate(mp[0], start, end, REMOTE_STORE_1_ID);
    Assertions.assertEquals("{\"OK\":2}",
            tsamjp.internalMoveByIdAndDate(mp[0], start, end, REMOTE_STORE_1_ID),
            "Both versions of " + mp[0] + " should move");

    EasyMock.verify(sr);
  }

  @Test
  public void testInternalByIdAndDate() throws NotFoundException, ServiceRegistryException {
    Date start = new Date();
    Date before = new Date();
    String[] mp = createAndAddMediaPackagesSimple(2, 2, 2, Optional.empty());
    Date after = new Date();
    //Non terminal query, but internal test so we create terminal expectations
    createIdAndVersionExpectation(mp[1], 0, 2);
    EasyMock.replay(sr);

    Assertions.assertEquals("{}",
            tsamjp.internalMoveByIdAndDate("fake", start, before, REMOTE_STORE_1_ID),
            "No versions exist between the start and before test values");
    Assertions.assertEquals("{\"OK\":2}",
            tsamjp.internalMoveByIdAndDate(mp[1], before, after, REMOTE_STORE_1_ID),
            "Both versions of " + mp[1] + " should move");
    Assertions.assertEquals("{}",
            tsamjp.internalMoveByIdAndDate(mp[1], after, new Date(), REMOTE_STORE_1_ID),
            "No versions of " + mp[1] + " should move");
  }

  @Test
  public void testProcessByIdAndDate() throws NotFoundException, ServiceRegistryException {
    String[] mp = createAndAddMediaPackagesSimple(2, 2, 2, Optional.empty());
    //Non terminal query, but internal test so we create terminal expectations
    List<Job> jobs = createDateTriggerJob(mp, 2);
    EasyMock.replay(sr);

    for (Job j : jobs) {
      Assertions.assertEquals("OK", tsamjp.process(j));
    }
    EasyMock.verify(sr);
  }

  private Job createIdExpectation(String mpId) throws ServiceRegistryException {
    List<String> args = new LinkedList<String>();
    args.add(REMOTE_STORE_1_ID);
    args.add(mpId);
    createExpectation(
        AssetManagerJobProducer.Operation.MoveById.toString(),
        args,
        AssetManagerJobProducer.NONTERMINAL_JOB_LOAD
    );
    return createTriggerJob(args, AssetManagerJobProducer.NONTERMINAL_JOB_LOAD);
  }

  private List<Job> createIdAndVersionExpectation(String mpId, int start, int end) throws ServiceRegistryException {
    List<Job> jobs = new LinkedList<Job>();
    for (int i = start; i < end; i++) {
      List<String> args = new LinkedList<String>();
      args.add(REMOTE_STORE_1_ID);
      args.add(mpId);
      args.add(VersionImpl.mk(i).toString());
      jobs.add(createTriggerJob(args, AssetManagerJobProducer.JOB_LOAD));
      createExpectation(
          AssetManagerJobProducer.Operation.MoveByIdAndVersion.toString(),
          args,
          AssetManagerJobProducer.JOB_LOAD
      );
    }
    return jobs;
  }

  private void createDateExpectation(Date start, Date end) throws ServiceRegistryException {
    List<String> args = new LinkedList<String>();
    args.add(REMOTE_STORE_1_ID);
    args.add(Long.toString(start.getTime()));
    args.add(Long.toString(end.getTime()));
    createExpectation(
        AssetManagerJobProducer.Operation.MoveByDate.toString(),
        args,
        AssetManagerJobProducer.NONTERMINAL_JOB_LOAD
    );
  }

  private void createIdAndDateExpectation(String mpId, Date start, Date end) throws ServiceRegistryException {
    List<String> args = new LinkedList<String>();
    args.add(REMOTE_STORE_1_ID);
    args.add(mpId);
    args.add(Long.toString(start.getTime()));
    args.add(Long.toString(end.getTime()));
    createExpectation(
        AssetManagerJobProducer.Operation.MoveByIdAndDate.toString(),
        args,
        AssetManagerJobProducer.NONTERMINAL_JOB_LOAD
    );
  }

  /**
   * Creates an EasyMock expectation of a call to ServiceRegistry.createJob
   * @param operation
   *   The operation to expect
   * @param args
   *   The arguments for the job
   * @param jobload
   *   The job's load
   * @throws ServiceRegistryException
   */
  private void createExpectation(String operation, List<String> args, float jobload) throws ServiceRegistryException {
    EasyMock.expect(
            sr.createJob(
                    EasyMock.eq(AssetManagerJobProducer.JOB_TYPE),
                    EasyMock.eq(operation),
                    EasyMock.eq(args),
                    EasyMock.isNull(String.class),
                    EasyMock.eq(true),
                    EasyMock.eq(jobload)
            )
        ).andReturn(new JobImpl()).once();
  }

  /**
   * Creates a {@link Job} which can be used to test the process method in {@link AssetManagerJobProducer}
   * @param args
   *   The job's args value
   * @param jobload
   *   The job's load value
   * @return
   *   The job, appropriately configured
   */
  private Job createTriggerJob(List<String> args, float jobload) {
    Job triggerJob = new JobImpl();
    triggerJob.setJobType(AssetManagerJobProducer.JOB_TYPE);
    //Note, all of the methods which use these returned jobs are expecting terminal jobs!
    triggerJob.setOperation(AssetManagerJobProducer.Operation.MoveByIdAndVersion.toString());
    triggerJob.setArguments(args);
    triggerJob.setPayload(null);
    triggerJob.setDispatchable(true);
    triggerJob.setJobLoad(jobload);
    return triggerJob;
  }

  /**
   * Creates a {@link Job} which can be used to test the process method in {@link AssetManagerJobProducer}
   * @param mps
   *   The mediapackage ids
   * @param numVersions
   *   The number of jobs to create (equal to the number of versions present)
   * @return
   *   The job, appropriately configured
   */
  private List<Job> createDateTriggerJob(String[] mps, int numVersions) {
    List<Job> jobs = new LinkedList<Job>();
    for (String mp : mps) {
      for (int i = 0; i < numVersions; i++) {
        List args = new LinkedList<String>();
        args.add(REMOTE_STORE_1_ID);
        args.add(mp);
        args.add(VersionImpl.mk(i).toString());
        jobs.add(createTriggerJob(args, AssetManagerJobProducer.JOB_LOAD));
      }
    }
    return jobs;
  }
}
