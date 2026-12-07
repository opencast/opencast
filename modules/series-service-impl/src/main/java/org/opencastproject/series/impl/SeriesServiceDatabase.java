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

package org.opencastproject.series.impl;

import org.opencastproject.metadata.dublincore.DublinCoreCatalog;
import org.opencastproject.security.api.AccessControlList;
import org.opencastproject.security.api.UnauthorizedException;
import org.opencastproject.series.api.Series;
import org.opencastproject.series.impl.persistence.SeriesEntity;
import org.opencastproject.util.NotFoundException;
import org.opencastproject.util.data.Tuple;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * API that defines persistent storage of series.
 *
 */
public interface SeriesServiceDatabase {

  /**
   * Store (or update) series.
   *
   * @param dc
   *          {@link DublinCoreCatalog} representing series
   * @return Dublin Core catalog representing newly created series or null if series Dublin Core was updated
   * @throws SeriesServiceDatabaseException
   *           if exception occurs
   * @throws UnauthorizedException
   *           if the current user is not authorized to perform this action
   */
  DublinCoreCatalog storeSeries(DublinCoreCatalog dc) throws SeriesServiceDatabaseException, UnauthorizedException;

  /**
   * Store access control associated with specified series. IllegalArgumentException is thrown if accessControl
   * parameter is null.
   *
   * @param seriesID
   *          ID of series to associate access control with
   * @param accessControl
   *          {@link AccessControlList} representing access control rules for specified series
   * @return true if update happened, false if there was no previous entry
   * @throws NotFoundException
   *           if series with specified ID does not exist
   * @throws SeriesServiceDatabaseException
   *           if exception occurred
   */
  boolean storeSeriesAccessControl(String seriesID, AccessControlList accessControl) throws NotFoundException,
          SeriesServiceDatabaseException, UnauthorizedException;

  /**
   * Removes series from persistent storage.
   *
   * @param seriesId
   *          ID of the series to be removed
   * @throws SeriesServiceDatabaseException
   *           if exception occurs
   * @throws NotFoundException
   *           if series with specified ID is not found
   */
  void deleteSeries(String seriesId) throws SeriesServiceDatabaseException, NotFoundException;

  /**
   * Removes the series property from persistent storage.
   *
   * @param seriesId
   *          ID of the series to be removed.
   * @param propertyName
   *          The unique name of the property to delete.
   * @throws SeriesServiceDatabaseException
   *           if exception occurs
   * @throws NotFoundException
   *           if series with specified ID is not found or if there is no property with the property name
   */
  void deleteSeriesProperty(String seriesId, String propertyName) throws SeriesServiceDatabaseException,
          NotFoundException, UnauthorizedException;

  /**
   * Returns all series in persistent storage.
   *
   * @return {@link Tuple} array representing stored series
   * @throws SeriesServiceDatabaseException
   *           if exception occurs
   */
  List<SeriesEntity> getAllSeries() throws SeriesServiceDatabaseException;

  /**
   * Returns all series (including deleted ones!) that have been modified in the
   * given date range {@code from} (inclusive) -- {@code to} (exclusive). At
   * most {@code limit} many series are returned. ACLs/permissions are NOT
   * checked as this is only intended to be used in an administrative context.
   */
  List<Series> getAllForAdministrativeRead(Date from, Optional<Date> to, int limit)
          throws SeriesServiceDatabaseException, UnauthorizedException;

  /**
   * Retrieves ACL for series with given ID.
   *
   * @param seriesID
   *          series for which ACL will be retrieved
   * @return {@link AccessControlList} of series or null if series does not have ACL associated with it
   * @throws NotFoundException
   *           if series with given ID does not exist
   * @throws SeriesServiceDatabaseException
   *           if exception occurred
   * @throws UnauthorizedException
   *           if the current user is not authorized to perform this action
   */
  AccessControlList getAccessControlList(String seriesID) throws NotFoundException, SeriesServiceDatabaseException,
          UnauthorizedException;

  /**
   * Gets a single series by its identifier.
   *
   * @param seriesId
   *          the series identifier
   * @return the dublin core catalog for this series
   * @throws NotFoundException
   *           if there is no series with this identifier
   * @throws SeriesServiceDatabaseException
   *           if there is a problem communicating with the underlying data store
   * @throws UnauthorizedException
   *           if the current user is not authorized to perform this action
   */
  DublinCoreCatalog getSeries(String seriesId) throws NotFoundException, SeriesServiceDatabaseException,
          UnauthorizedException;

  /**
   * Get the properties for particular series
   *
   * @param seriesId
   *          The unique series id to retrieve the properties for.
   * @return A {@link Map} of the properties names and values.
   * @throws NotFoundException
   *           Thrown if the series can't be found.
   * @throws SeriesServiceDatabaseException
   *           If exception occurred
   */
  Map<String, String> getSeriesProperties(String seriesId) throws NotFoundException, SeriesServiceDatabaseException,
          UnauthorizedException;

  /**
   * Get a series property if it exists
   *
   * @param seriesId
   *          The id used to get the series.
   * @param propertyName
   *          The unique name for the property.
   * @return The property value
   * @throws NotFoundException
   *           Thrown if the series or the property doesn't exist.
   * @throws SeriesServiceDatabaseException
   *           Thrown for all other Exceptions.
   */
  String getSeriesProperty(String seriesId, String propertyName) throws NotFoundException,
          SeriesServiceDatabaseException, UnauthorizedException;

  int countSeries() throws SeriesServiceDatabaseException;

  /**
   * Updates a series' property.
   *
   * @param seriesId
   *          The id of the series to add or update the property for.
   * @param propertyName
   *          A unique name for the property.
   * @param propertyValue
   *          The value for the property.
   * @throws NotFoundException
   *           Thrown if the series cannot be found.
   * @throws SeriesServiceDatabaseException
   *           Thrown if another exception occurred
   */
  void updateSeriesProperty(String seriesId, String propertyName, String propertyValue) throws NotFoundException,
          SeriesServiceDatabaseException, UnauthorizedException;

  /**
   * Returns true if the series with the given identifier contains an element with the given type.
   *
   * @param seriesId
   *          the series identifier
   * @param type
   *          the element type
   * @return true, if the element exits; false otherwise
   * @throws SeriesServiceDatabaseException
   *           if there was an error while checking if the element exits
   */
  boolean existsSeriesElement(String seriesId, String type) throws SeriesServiceDatabaseException;

  /**
   * Adds or updates a series element in the series service database.
   *
   * @param seriesId
   *          the series identifier
   * @param type
   *          the element type
   * @param data
   *          the element data
   * @return true if the element could be added/updated; false if no such series exists
   * @throws SeriesServiceDatabaseException
   *           if an error occurs while saving the element in the database
   */
  boolean storeSeriesElement(String seriesId, String type, byte[] data) throws SeriesServiceDatabaseException;

  /**
   * Deletes an element of a given type from a series
   *
   * @param seriesId
   *          the series identifier
   * @param type
   *          the element type
   * @return true if the element could be deleted; false if no such series/element exists
   * @throws SeriesServiceDatabaseException
   *           if an error occurs while removing the element from the database
   */
  boolean deleteSeriesElement(String seriesId, String type) throws SeriesServiceDatabaseException;

  /**
   * Returns the data of a series element.
   *
   * @param seriesId
   *          the series identifier
   * @param type
   *          the element type
   * @return the element data or {@code Opt.none()} if no such series/element exists
   * @throws SeriesServiceDatabaseException
   *           if an error occurs while retrieving the element from the database
   */
  Optional<byte[]> getSeriesElement(String seriesId, String type) throws SeriesServiceDatabaseException;

  /**
   * Returns all elements of a series or an empty map if the series does not contain any elements. The key of the map
   * marks the element type.
   *
   * @param seriesId
   *          the series identifier
   * @return a map of series elements or {@code Opt.none()} if no such series exists
   * @throws SeriesServiceDatabaseException
   *           if an error occurs while retrieving the element from the database
   */
  Optional<Map<String, byte[]>> getSeriesElements(String seriesId) throws SeriesServiceDatabaseException;

}
