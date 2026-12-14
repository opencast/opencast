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

package org.opencastproject.basicstatistics.persistence;

import org.opencastproject.basicstatistics.ItemType;
import org.opencastproject.basicstatistics.RawEvent;
import org.opencastproject.basicstatistics.RawEventConsumerProgress;
import org.opencastproject.basicstatistics.RawEventRef;
import org.opencastproject.basicstatistics.StatisticsVersion;
import org.opencastproject.db.DBSession;
import org.opencastproject.db.DBSessionFactory;
import org.opencastproject.util.requests.SortCriterion;

import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;

import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.TypedQuery;

@Component(
    immediate = true,
    service = { BasicStatisticsDatabaseService.class },
    property = {
        "service.description=Basic Statistics Database Service"
    }
)
public class BasicStatisticsDatabaseServiceImpl implements BasicStatisticsDatabaseService {

  /** JPA persistence unit name */
  public static final String PERSISTENCE_UNIT = "org.opencastproject.basicstatistics";
  private static final Logger logger = LoggerFactory.getLogger(BasicStatisticsDatabaseServiceImpl.class);
  /** Factory used to create {@link EntityManager}s for transactions */
  private EntityManagerFactory emf;

  private DBSessionFactory dbSessionFactory;
  private DBSession db;

  /** OSGi DI */
  @Reference(target = "(osgi.unit.name=org.opencastproject.basicstatistics)")
  public void setEntityManagerFactory(EntityManagerFactory emf) {
    this.emf = emf;
  }

  @Reference
  public void setDBSessionFactory(DBSessionFactory dbSessionFactory) {
    this.dbSessionFactory = dbSessionFactory;
  }

  @Activate
  public void activate(ComponentContext cc) {
    logger.info("Activating persistence manager for basic statistics");
    db = dbSessionFactory.createSession(emf);
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#getRawEvents(String, int, int, SortCriterion)
   */
  @Override
  public List<RawEvent> getRawEvents(String organizationId, int limit, int offset,
          SortCriterion sortCriterion) throws BasicStatisticsDatabaseException {
    try {
      return db.exec(em -> {
        var criteriaBuilder = em.getCriteriaBuilder();
        var criteriaQuery = criteriaBuilder.createQuery(RawEvent.class);
        var from = criteriaQuery.from(RawEvent.class);
        criteriaQuery.select(from).where(criteriaBuilder.equal(from.get("organization"), organizationId));

        if (sortCriterion.getOrder().equals(SortCriterion.Order.Ascending)) {
          criteriaQuery.orderBy(criteriaBuilder.asc(from.get(sortCriterion.getFieldName())));
        } else if (sortCriterion.getOrder().equals(SortCriterion.Order.Descending)) {
          criteriaQuery.orderBy(criteriaBuilder.desc(from.get(sortCriterion.getFieldName())));
        }

        TypedQuery<RawEvent> allQuery = em.createQuery(criteriaQuery);

        allQuery.setMaxResults(limit);
        allQuery.setFirstResult(offset);

        return allQuery.getResultList();
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Error fetching raw events from database", e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#getRawEventRefs(Instant, Instant)
   */
  @Override
  public List<RawEventRef> getRawEventRefs(Instant from, Instant to) throws BasicStatisticsDatabaseException {
    try {
      return db.exec(em -> {
        TypedQuery<RawEventRef> query = em.createNamedQuery("RawEvent.findRefsBetween", RawEventRef.class);
        query.setParameter("from", from);
        query.setParameter("to", to);
        return query.getResultList();
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Error fetching raw events from " + from + " to " + to, e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#getRawEvents(Instant, Instant)
   */
  @Override
  public List<RawEvent> getRawEvents(Instant from, Instant to) throws BasicStatisticsDatabaseException {
    try {
      return db.exec(em -> {
        TypedQuery<RawEvent> query = em.createNamedQuery("RawEvent.findBetween", RawEvent.class);
        query.setParameter("from", from);
        query.setParameter("to", to);
        return query.getResultList();
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Error fetching raw events from " + from + " to " + to, e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#getOldestRawEventTimestamp(Instant)
   */
  @Override
  public Instant getOldestRawEventTimestamp(Instant from) throws BasicStatisticsDatabaseException {
    try {
      return db.exec(em -> {
        TypedQuery<Instant> query = em.createNamedQuery("RawEvent.findTimestampsFrom", Instant.class);
        query.setParameter("from", from);
        query.setMaxResults(1);
        return query.getResultList().stream().findFirst().orElse(null);
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Error fetching the oldest raw event from " + from, e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#getRawEvents(String, ItemType, String, Instant, Instant)
   */
  @Override
  public List<RawEvent> getRawEvents(String organization, ItemType itemType, String itemId, Instant from,
      Instant to) throws BasicStatisticsDatabaseException {
    try {
      return db.exec(em -> {
        TypedQuery<RawEvent> query = em.createNamedQuery("RawEvent.findByItemDay", RawEvent.class);
        query.setParameter("organization", organization);
        query.setParameter("itemType", itemType);
        query.setParameter("itemId", itemId);
        query.setParameter("dayStart", from);
        query.setParameter("dayEnd", to);
        return query.getResultList();
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Error fetching raw events for " + itemId, e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#createRawEvents(List<RawEvent>)
   */
  @Override
  public void createRawEvents(List<RawEvent> events) throws BasicStatisticsDatabaseException {
    try {
      db.execTx(em -> {
        for (RawEvent event : events) {
          em.persist(event);
        }
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Could not persist raw events", e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#ensureVersionRecorded()
   */
  @Override
  public void ensureVersionRecorded() throws BasicStatisticsDatabaseException {
    try {
      db.execTx(em -> {
        List<StatisticsVersion> latest = findLatest(em);
        if (latest.isEmpty()) {
          em.persist(new StatisticsVersion(1, StatisticsVersion.CURRENT_VERSION, Instant.now()));
        } else if (latest.get(0).getVersion() != StatisticsVersion.CURRENT_VERSION) {
          em.persist(new StatisticsVersion(latest.get(0).getRevision() + 1, StatisticsVersion.CURRENT_VERSION,
              Instant.now()));
        }
      });
    } catch (Exception e) {
      // If another node appended its entry first, the unique revision rejected ours. That is fine as long as what it
      // appended is the current version. Anything else (e.g. a node running a different version) is an error.
      try {
        if (isLatestVersionCurrent()) {
          return;
        }
      } catch (RuntimeException recheckFailure) {
        e.addSuppressed(recheckFailure);
      }
      throw new BasicStatisticsDatabaseException("Could not record statistics version", e);
    }
  }

  private boolean isLatestVersionCurrent() {
    return db.exec(em -> {
      List<StatisticsVersion> latest = findLatest(em);
      return !latest.isEmpty() && latest.get(0).getVersion() == StatisticsVersion.CURRENT_VERSION;
    });
  }

  private static List<StatisticsVersion> findLatest(EntityManager em) {
    var query = em.createNamedQuery("StatisticsVersion.findLatest", StatisticsVersion.class);
    query.setMaxResults(1);
    return query.getResultList();
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#getVersion1Timestamp()
   */
  @Override
  public Instant getVersion1Timestamp() throws BasicStatisticsDatabaseException {
    try {
      return db.exec(em -> {
        var query = em.createNamedQuery("StatisticsVersion.findByVersion", StatisticsVersion.class);
        query.setParameter("version", 1);
        query.setMaxResults(1);
        List<StatisticsVersion> results = query.getResultList();
        return results.isEmpty() ? null : results.get(0).getActivatedAt();
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Could not fetch statistics version history", e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#deleteRawEventsBefore(Instant)
   */
  @Override
  public long deleteRawEventsBefore(Instant cutoff) throws BasicStatisticsDatabaseException {
    try {
      return db.execTx(em -> (long) em.createQuery("DELETE FROM RawEvent e WHERE e.timestamp < :cutoff")
          .setParameter("cutoff", cutoff)
          .executeUpdate());
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Could not delete raw events before " + cutoff, e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#getConsumerProgress()
   */
  @Override
  public List<RawEventConsumerProgress> getConsumerProgress() throws BasicStatisticsDatabaseException {
    try {
      return db.exec(em -> {
        return em.createQuery("SELECT p FROM RawEventConsumerProgress p", RawEventConsumerProgress.class)
            .getResultList();
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Could not fetch the progress of raw event consumers", e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#getProcessedUntil(String)
   */
  @Override
  public Instant getProcessedUntil(String consumer) throws BasicStatisticsDatabaseException {
    try {
      return db.exec(em -> {
        RawEventConsumerProgress progress = em.find(RawEventConsumerProgress.class, consumer);
        return progress == null ? null : progress.getProcessedUntil();
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Could not fetch the progress of raw event consumer " + consumer, e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#setProcessedUntil(String, Instant)
   */
  @Override
  public void setProcessedUntil(String consumer, Instant processedUntil) throws BasicStatisticsDatabaseException {
    try {
      db.execTx(em -> {
        RawEventConsumerProgress progress = em.find(RawEventConsumerProgress.class, consumer);
        if (progress == null) {
          em.persist(new RawEventConsumerProgress(consumer, processedUntil));
        } else {
          progress.setProcessedUntil(processedUntil);
        }
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Could not record the progress of raw event consumer " + consumer, e);
    }
  }

  /**
   * {@inheritDoc}
   * @see BasicStatisticsDatabaseServiceImpl#deleteConsumerProgress(String)
   */
  @Override
  public void deleteConsumerProgress(String consumer) throws BasicStatisticsDatabaseException {
    try {
      db.execTx(em -> {
        RawEventConsumerProgress progress = em.find(RawEventConsumerProgress.class, consumer);
        if (progress != null) {
          em.remove(progress);
        }
      });
    } catch (Exception e) {
      throw new BasicStatisticsDatabaseException("Could not delete the progress of raw event consumer " + consumer, e);
    }
  }
}
