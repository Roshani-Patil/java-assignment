package com.fulfilment.application.monolith.stores;

import com.fulfilment.application.monolith.common.InputRules;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jboss.logging.Logger;

/**
 * Integration with the legacy store register, which must mirror every store we create or update.
 *
 * <p>This is a stand-in: instead of calling the legacy system it writes the store to a temporary
 * file, reads it back and deletes it. It is only ever called by {@link LegacyStoreSyncObserver},
 * after the change has been committed to our database.
 */
@ApplicationScoped
public class LegacyStoreManagerGateway {

  private static final Logger LOGGER = Logger.getLogger(LegacyStoreManagerGateway.class);

  /** Registers a newly created store in the legacy system. */
  public void createStoreOnLegacySystem(Store store) {
    send("created", store);
  }

  /** Sends the current state of an updated store to the legacy system. */
  public void updateStoreOnLegacySystem(Store store) {
    send("updated", store);
  }

  private void send(String change, Store store) {
    Path tempFile = null;
    try {
      // Fixed prefix: createTempFile needs >= 3 characters, and a store name may be shorter or
      // contain characters that are not valid in file names.
      tempFile = Files.createTempFile("store-", ".txt");
      String content =
          "Store "
              + change
              + ". [ name ="
              + store.name
              + " ] [ items on stock ="
              + store.quantityProductsInStock
              + "]";
      Files.writeString(tempFile, content, StandardCharsets.UTF_8);
      String readBack = Files.readString(tempFile, StandardCharsets.UTF_8);
      LOGGER.debugf("Legacy payload for store %d: %s", store.id, InputRules.forLog(readBack));
      LOGGER.infof("Legacy system: store %d %s", store.id, change);
    } catch (IOException e) {
      // The change is already committed in our database; the legacy copy is now out of date.
      LOGGER.errorf(e, "Legacy system NOT updated for store %d (%s): %s", store.id, change, e.getMessage());
    } finally {
      if (tempFile != null) {
        try {
          Files.deleteIfExists(tempFile);
        } catch (IOException e) {
          LOGGER.warnf("Could not delete temporary file %s", tempFile);
        }
      }
    }
  }
}
