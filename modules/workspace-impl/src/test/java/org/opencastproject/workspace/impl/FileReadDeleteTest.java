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

package org.opencastproject.workspace.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencastproject.util.IoSupport.withResource;
import static org.opencastproject.util.data.functions.Misc.chuck;

import org.opencastproject.util.FileSupport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.WritableByteChannel;
import java.util.UUID;
import java.util.function.Function;

public class FileReadDeleteTest {
  private static final String FILE = "/opencast_header.gif";

  private static final Logger logger = LoggerFactory.getLogger(FileReadDeleteTest.class);

  private final Object start = new Object();
  private volatile long totalRead = 0;
  private long expectedSize = 0;

  @BeforeEach
  public void setUp() {
    totalRead = 0;
    expectedSize = resourceAsFile(FILE).length();
  }

  @Test
  public void testFileDeletionWhileReadingIo() throws Exception {
    testFileDeletionWhileReading(readIo);
  }

  @Test
  public void testFileDeletionWhileReadingNio() throws Exception {
    testFileDeletionWhileReading(readNio);
  }

  private void testFileDeletionWhileReading(final Function<FileInputStream, Function<Long, Long>> mkReader)
          throws Exception {
    final File source = resourceAsFile(FILE);
    final File work = FileSupport.copy(source, new File(source.getParentFile(), UUID.randomUUID().toString() + ".tmp"));
    assertTrue(work.exists(), "Work file could not be created");
    try {
      final Thread readerThread = new Thread(mkRunnable(work, mkReader));
      synchronized (start) {
        readerThread.start();
        // wait for reader
        start.wait();
      }
      assertEquals(0, totalRead, "Reader already finished");
      assertTrue(work.delete(), "File could not be deleted");
      assertFalse(work.exists(), "File still exists");
      logger.debug("Work file deleted");
      // wait for reader to complete
      readerThread.join();
      assertEquals(expectedSize, totalRead, "File not completely read");
    } finally {
      // cleanup
      FileSupport.delete(work);
      assertFalse(work.exists());
    }
  }

  /** Create a runnable containing a reader created from a <code>readerMaker</code>. */
  private Runnable mkRunnable(final File file, final Function<FileInputStream, Function<Long, Long>> readerMaker) {
    return () -> {
      try {
        withResource(new FileInputStream(file), in -> {
          mkReaderFrom(in, readerMaker);
          return null;
        });
      } catch (FileNotFoundException e) {
        chuck(e);
      }
    };
  }

  /**
   * Create a read effect from a <code>readerMaker</code> function.
   * This read effect will be used to consume a file input stream.
   */
  private void mkReaderFrom(FileInputStream in, Function<FileInputStream, Function<Long, Long>> readerMaker) {
    logger.debug("Start reading");
    long total = 0L;
    long read;
    final Function<Long, Long> readFile = readerMaker.apply(in);
    try {
      while ((read = readFile.apply(total)) > 0) {
        total = total + read;
        logger.debug("Read " + total);
        if (total > 3000) {
          synchronized (start) {
            start.notifyAll();
          }
        }
        Thread.sleep(100);
      }
      totalRead = total;
      logger.debug("File completely read " + total);
    } catch (Throwable e) {
      e.printStackTrace();
    }
  }

  /** NIO based file reader. */
  private Function<FileInputStream, Function<Long, Long>> readNio =
      in -> {
        final FileChannel channel = in.getChannel();
        final Sink sink = new Sink();
        return total -> {
          try {
            return channel.transferTo(total, 1024, sink);
          } catch (Exception e) {
            return chuck(e);
          }
        };
      };


  /** Normal IO based file reader. */
  private Function<FileInputStream, Function<Long, Long>> readIo =
      in -> {
        final byte[] buffer = new byte[1024];
        return total -> {
          try {
            int read = in.read(buffer);
            return (long) read;
          } catch (Exception e) {
            return chuck(e);
          }
        };
      };


  private File resourceAsFile(String resource) {
    try {
      return new File(this.getClass().getResource(resource).toURI());
    } catch (URISyntaxException e) {
      return chuck(e);
    }
  }

  private static final class Sink implements WritableByteChannel {
    private boolean closed = false;

    @Override public int write(ByteBuffer byteBuffer) throws IOException {
      return byteBuffer.limit();
    }

    @Override public boolean isOpen() {
      return !closed;
    }

    @Override public void close() throws IOException {
      closed = true;
    }
  }
}
