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

package org.opencastproject.security.api;

/**
 * An exception that indicates that a stream did not contain properly formatted access control list.
 */
public class AccessControlParsingException extends Exception {

  /** The java.io serialization UID */
  private static final long serialVersionUID = 8131459988616958901L;

  /**
   * Constructs a new exception from a specific cause.
   */
  public AccessControlParsingException(Throwable cause) {
    super(cause);
  }

  /**
   * Constructs a new exception with a message describing what is wrong with the access control list.
   */
  public AccessControlParsingException(String message) {
    super(message);
  }

  /**
   * Constructs a new exception with a message describing what is wrong with the access control list and its cause.
   */
  public AccessControlParsingException(String message, Throwable cause) {
    super(message, cause);
  }
}
