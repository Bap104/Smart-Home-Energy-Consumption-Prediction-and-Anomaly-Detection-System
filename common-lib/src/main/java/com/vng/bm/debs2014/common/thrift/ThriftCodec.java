package com.vng.bm.debs2014.common.thrift;

import org.apache.thrift.TBase;
import org.apache.thrift.TDeserializer;
import org.apache.thrift.TException;
import org.apache.thrift.TSerializer;
import org.apache.thrift.protocol.TBinaryProtocol;

import java.util.function.Supplier;

/**
 * Thread-safe Thrift binary protocol codec preserving original wire format.
 */
public final class ThriftCodec {

    private static final ThreadLocal<TSerializer> SERIALIZER = ThreadLocal.withInitial(() -> {
        try {
            return new TSerializer(new TBinaryProtocol.Factory());
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize Thrift TSerializer", e);
        }
    });

    private static final ThreadLocal<TDeserializer> DESERIALIZER = ThreadLocal.withInitial(() -> {
        try {
            return new TDeserializer(new TBinaryProtocol.Factory());
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize Thrift TDeserializer", e);
        }
    });

    private ThriftCodec() {
    }

    public static byte[] serialize(TBase<?, ?> message) throws TException {
        return SERIALIZER.get().serialize(message);
    }

    public static <T extends TBase<?, ?>> T deserialize(byte[] bytes, Supplier<T> factory) throws TException {
        T instance = factory.get();
        DESERIALIZER.get().deserialize(instance, bytes);
        return instance;
    }
}
