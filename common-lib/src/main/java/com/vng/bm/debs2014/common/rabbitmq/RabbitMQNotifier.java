package com.vng.bm.debs2014.common.rabbitmq;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.vng.bm.debs2014.common.config.AppConfig;
import com.vng.bm.debs2014.common.thrift.ThriftCodec;
import org.apache.log4j.Logger;
import org.apache.thrift.TBase;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

/**
 * Publishes Apache Thrift messages to a fanout RabbitMQ exchange with startup retry.
 */
public abstract class RabbitMQNotifier<T extends TBase<?, ?>> {

    protected final Logger LOG = Logger.getLogger(this.getClass());
    protected final String exchangeName;
    protected final Connection connection;
    private final ThreadLocal<Channel> channelThreadLocal = new ThreadLocal<>();

    protected RabbitMQNotifier(String exchangeName) {
        this.exchangeName = exchangeName;
        String host = AppConfig.get("RABBITMQ_HOST", "rabbitmq.host", "rabbitmq");
        int port = AppConfig.getInt("RABBITMQ_PORT", "rabbitmq.port", 5672);
        String username = AppConfig.getRequired("RABBITMQ_USER");
        String password = AppConfig.getRequired("RABBITMQ_PASSWORD");

        ConnectionFactory factory = new ConnectionFactory();
        factory.setHost(host);
        factory.setPort(port);
        factory.setUsername(username);
        factory.setPassword(password);
        factory.setAutomaticRecoveryEnabled(true);
        factory.setNetworkRecoveryInterval(3000);

        this.connection = connectWithRetry(factory, host, port);
    }

    private Connection connectWithRetry(ConnectionFactory factory, String host, int port) {
        int maxAttempts = 30;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                Connection conn = factory.newConnection("notifier-" + exchangeName);
                try (Channel ch = conn.createChannel()) {
                    ch.exchangeDeclare(exchangeName, "fanout");
                }
                LOG.info("Connected RabbitMQ Notifier for exchange '" + exchangeName + "' at " + host + ":" + port);
                return conn;
            } catch (IOException | TimeoutException e) {
                LOG.warn("Waiting for RabbitMQ (" + exchangeName + ") attempt " + attempt + "/" + maxAttempts + ": " + e.getMessage());
                try {
                    Thread.sleep(2000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("Interrupted while connecting RabbitMQNotifier", ie);
                }
            }
        }
        throw new RuntimeException("Failed to connect RabbitMQNotifier for " + exchangeName);
    }

    protected Channel getChannel() throws IOException {
        Channel channel = channelThreadLocal.get();
        if (channel == null || !channel.isOpen()) {
            channel = connection.createChannel();
            channel.exchangeDeclare(exchangeName, "fanout");
            channelThreadLocal.set(channel);
        }
        return channel;
    }

    public void send(T message) {
        try {
            byte[] bytes = ThriftCodec.serialize(message);
            getChannel().basicPublish(exchangeName, "", null, bytes);
        } catch (Exception e) {
            LOG.error("Failed to publish to exchange '" + exchangeName + "': " + e.getMessage(), e);
        }
    }
}
