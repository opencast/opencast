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

package org.opencastproject.basicstatisticsaggregation.persistence;

import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatisticsaggregation.AggregatedEvent;
import org.opencastproject.basicstatisticsaggregation.AggregatedTotal;
import org.opencastproject.db.DBSession;
import org.opencastproject.db.DBSessionFactory;

import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.TypedQuery;

@Component(
    immediate = true,
    service = { BasicStatisticsAggregationDatabaseService.class },
    property = {
        "service.description=Basic Statistics Aggregation Database Service"
    }
)
public class BasicStatisticsAggregationDatabaseServiceImpl implements BasicStatisticsAggregationDatabaseService {

  /** JPA persistence unit name */
  public static final String PERSISTENCE_UNIT = "org.opencastproject.basicstatisticsaggregation";

  private static final Logger logger = LoggerFactory.getLogger(BasicStatisticsAggregationDatabaseServiceImpl.class);

  private EntityManagerFactory emf;
  private DBSessionFactory dbSessionFactory;
  private DBSession db;

  @Reference(target = "(osgi.unit.name=org.opencastproject.basicstatisticsaggregation)")
  public void setEntityManagerFactory(EntityManagerFactory emf) {
    this.emf = emf;
  }

  @Reference
  public void setDBSessionFactory(DBSessionFactory dbSessionFactory) {
    this.dbSessionFactory = dbSessionFactory;
  }

  @Activate
  public void activate(ComponentContext cc) {
    logger.info("Activating persistence manager for basic statistics aggregation");
    db = dbSessionFactory.createSession(emf);
  }

  @Override
  public AggregatedEvent getAggregatedEvent(String organization, ItemType itemType, String itemId, LocalDate day)
          throws BasicStatisticsAggregationDatabaseException {
    try {
      return db.exec(em -> {
        return findByDay(em, organization, itemType, itemId, day);
      });
    } catch (Exception e) {
      throw new BasicStatisticsAggregationDatabaseException("Could not fetch aggregated event", e);
    }
  }

  @Override
  public List<AggregatedEvent> getAggregatedEvents(String organization, ItemType itemType, String itemId,
      LocalDate from, LocalDate to) throws BasicStatisticsAggregationDatabaseException {
    try {
      return db.exec(em -> {
        TypedQuery<AggregatedEvent> query = em.createNamedQuery("AggregatedEvent.findByRange",
            AggregatedEvent.class);
        query.setParameter("organization", organization);
        query.setParameter("itemType", itemType);
        query.setParameter("itemId", itemId);
        query.setParameter("from", from);
        query.setParameter("to", to);
        return query.getResultList();
      });
    } catch (Exception e) {
      throw new BasicStatisticsAggregationDatabaseException("Could not fetch aggregated events", e);
    }
  }

  @Override
  public void updateAggregatedEventAndTotal(AggregatedEvent event, long viewsDelta, long watchtimeDelta,
      Instant changedAt) throws BasicStatisticsAggregationDatabaseException {
    try {
      db.execTx(em -> {
        boolean changed = persistEvent(em, event);
        applyTotalDelta(em, event.getOrganization(), event.getItemType(), event.getItemId(), viewsDelta,
            watchtimeDelta, changed, changedAt);
      });
    } catch (Exception e) {
      throw new BasicStatisticsAggregationDatabaseException("Could not persist aggregated event and total", e);
    }
  }

  @Override
  public AggregatedTotal getTotal(String organization, ItemType itemType, String itemId)
          throws BasicStatisticsAggregationDatabaseException {
    try {
      return db.exec(em -> {
        AggregatedTotal total = findTotal(em, organization, itemType, itemId);
        return total != null ? total : new AggregatedTotal(organization, itemType, itemId);
      });
    } catch (Exception e) {
      throw new BasicStatisticsAggregationDatabaseException("Could not fetch aggregated total", e);
    }
  }

  @Override
  public List<AggregatedTotal> getChangedTotals(String organization, ItemType itemType, Instant since, String after,
      Instant until, int limit) throws BasicStatisticsAggregationDatabaseException {
    try {
      return db.exec(em -> {
        TypedQuery<AggregatedTotal> query = em.createNamedQuery("AggregatedTotal.findChanged",
            AggregatedTotal.class);
        query.setParameter("organization", organization);
        query.setParameter("itemType", itemType);
        query.setParameter("since", since);
        query.setParameter("after", after);
        query.setParameter("until", until);
        query.setMaxResults(limit);
        return query.getResultList();
      });
    } catch (Exception e) {
      throw new BasicStatisticsAggregationDatabaseException("Could not fetch changed totals", e);
    }
  }

  @Override
  public TotalsSum sumTotals(String organization, ItemType itemType, Collection<String> itemIds)
          throws BasicStatisticsAggregationDatabaseException {
    // The PostgreSQL JDBC driver can send at most 32767 parameters with a statement, and a series can have more items
    final int chunkSize = 1000;
    List<String> ids = new ArrayList<>(itemIds);
    try {
      return db.exec(em -> {
        long views = 0;
        long watchtime = 0;
        for (int start = 0; start < ids.size(); start += chunkSize) {
          TypedQuery<Object[]> query = em.createNamedQuery("AggregatedTotal.sum", Object[].class);
          query.setParameter("organization", organization);
          query.setParameter("itemType", itemType);
          query.setParameter("itemIds", ids.subList(start, Math.min(start + chunkSize, ids.size())));
          Object[] sums = query.getSingleResult();
          // SUM is null if no item of the chunk has statistics
          views += sums[0] == null ? 0 : ((Number) sums[0]).longValue();
          watchtime += sums[1] == null ? 0 : ((Number) sums[1]).longValue();
        }
        return new TotalsSum(views, watchtime);
      });
    } catch (Exception e) {
      throw new BasicStatisticsAggregationDatabaseException("Could not sum up totals", e);
    }
  }

  /**
   * Finds the existing day, if any, and makes {@code event}'s values its new values.
   *
   * @return whether the day's values changed
   */
  private boolean persistEvent(EntityManager em, AggregatedEvent event) {
    AggregatedEvent existing = findByDay(em, event.getOrganization(), event.getItemType(), event.getItemId(),
        event.getDay());
    if (existing == null) {
      em.persist(event);
      return true;
    }
    boolean changed = !Arrays.equals(existing.getViews(), event.getViews())
        || !Arrays.equals(existing.getWatchtime(), event.getWatchtime());
    existing.setViews(event.getViews());
    existing.setWatchtime(event.getWatchtime());
    return changed;
  }

  /**
   * Finds the existing total, if any, and adds the given deltas to it, creating it first if necessary. A new total
   * always counts as changed.
   */
  private void applyTotalDelta(EntityManager em, String organization, ItemType itemType, String itemId,
      long viewsDelta, long watchtimeDelta, boolean changed, Instant changedAt) {
    AggregatedTotal total = findTotal(em, organization, itemType, itemId);
    if (total == null) {
      total = new AggregatedTotal(organization, itemType, itemId);
      total.setTotalViews(viewsDelta);
      total.setTotalWatchtime(watchtimeDelta);
      total.setLastChanged(changedAt);
      em.persist(total);
    } else {
      total.setTotalViews(total.getTotalViews() + viewsDelta);
      total.setTotalWatchtime(total.getTotalWatchtime() + watchtimeDelta);
      if (changed) {
        total.setLastChanged(changedAt);
      }
    }
  }

  private AggregatedEvent findByDay(EntityManager em, String organization, ItemType itemType, String itemId,
      LocalDate day) {
    TypedQuery<AggregatedEvent> query = em.createNamedQuery("AggregatedEvent.findByDay", AggregatedEvent.class);
    query.setParameter("organization", organization);
    query.setParameter("itemType", itemType);
    query.setParameter("itemId", itemId);
    query.setParameter("day", day);
    query.setMaxResults(1);
    List<AggregatedEvent> results = query.getResultList();
    return results.isEmpty() ? null : results.get(0);
  }

  private AggregatedTotal findTotal(EntityManager em, String organization, ItemType itemType, String itemId) {
    TypedQuery<AggregatedTotal> query = em.createNamedQuery("AggregatedTotal.find", AggregatedTotal.class);
    query.setParameter("organization", organization);
    query.setParameter("itemType", itemType);
    query.setParameter("itemId", itemId);
    query.setMaxResults(1);
    List<AggregatedTotal> results = query.getResultList();
    return results.isEmpty() ? null : results.get(0);
  }
}
