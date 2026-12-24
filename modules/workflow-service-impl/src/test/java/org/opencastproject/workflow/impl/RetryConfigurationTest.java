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

package org.opencastproject.workflow.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.opencastproject.workflow.api.RetryStrategy;
import org.opencastproject.workflow.api.WorkflowDefinition;
import org.opencastproject.workflow.api.WorkflowOperationDefinitionImpl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class RetryConfigurationTest {

  @TempDir
  private Path folder;

  private static WorkflowOperationDefinitionImpl operation(RetryStrategy retryStrategy, int maxAttempts) {
    WorkflowOperationDefinitionImpl operation = new WorkflowOperationDefinitionImpl("op", "Operation", null, true);
    if (retryStrategy != null) {
      operation.setRetryStrategy(retryStrategy);
    }
    operation.setMaxAttempts(maxAttempts);
    return operation;
  }

  @Test
  public void testValidRetryConfigurations() {
    new WorkflowOperationDefinitionImpl("op", "Operation", null, true).checkRetryConfiguration();
    operation(RetryStrategy.NONE, 1).checkRetryConfiguration();
    operation(RetryStrategy.RETRY, 2).checkRetryConfiguration();
    operation(RetryStrategy.HOLD, 5).checkRetryConfiguration();
  }

  @Test
  public void testMaxAttemptsWithoutRetryStrategy() {
    assertThrows(IllegalArgumentException.class, () -> operation(null, 2).checkRetryConfiguration());
    assertThrows(IllegalArgumentException.class, () -> operation(RetryStrategy.NONE, 3).checkRetryConfiguration());
  }

  @Test
  public void testRetryStrategyWithoutMaxAttempts() {
    assertThrows(IllegalArgumentException.class, () -> operation(RetryStrategy.RETRY, 1).checkRetryConfiguration());
    assertThrows(IllegalArgumentException.class, () -> operation(RetryStrategy.HOLD, 1).checkRetryConfiguration());
  }

  @Test
  public void testInvalidMaxAttempts() {
    assertThrows(IllegalArgumentException.class, () -> operation(null, 0).checkRetryConfiguration());
  }

  private File workflowFile(String operationOptions) throws Exception {
    File file = folder.resolve("retry-test.yaml").toFile();
    String yaml = "id: retry-test\n"
        + "operations:\n"
        + "  - id: publish-engage\n"
        + "    description: Publish\n"
        + operationOptions;
    Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    return file;
  }

  @Test
  public void testScannerAcceptsCompleteRetryConfiguration() throws Exception {
    File file = workflowFile("    retry-strategy: retry\n    max-attempts: 2\n");
    WorkflowDefinition def = new WorkflowDefinitionScanner().parseWorkflowDefinitionFile(file);
    assertNotNull(def);
    assertEquals(RetryStrategy.RETRY, def.getOperations().get(0).getRetryStrategy());
    assertEquals(2, def.getOperations().get(0).getMaxAttempts());
  }

  @Test
  public void testScannerRejectsMaxAttemptsWithoutRetryStrategy() throws Exception {
    File file = workflowFile("    max-attempts: 2\n");
    assertNull(new WorkflowDefinitionScanner().parseWorkflowDefinitionFile(file));
  }

  @Test
  public void testScannerRejectsRetryStrategyWithoutMaxAttempts() throws Exception {
    File file = workflowFile("    retry-strategy: hold\n");
    assertNull(new WorkflowDefinitionScanner().parseWorkflowDefinitionFile(file));
  }
}
