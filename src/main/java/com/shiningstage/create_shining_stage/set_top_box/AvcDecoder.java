package com.shiningstage.create_shining_stage.set_top_box;

import java.io.IOException;

/** Frame storage is borrowed until the next read on the same worker. */
interface AvcDecoder extends AutoCloseable {
    YuvFrame read() throws IOException;
    @Override default void close() {}
}
