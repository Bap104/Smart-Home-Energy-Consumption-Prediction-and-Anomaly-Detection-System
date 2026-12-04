package com.vng.bm.debs2014.common.rabbitmq;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.DeliverCallback;
import com.vng.bm.debs2014.common.config.AppConfig;
import com.vng.bm.debs2014.common.thrift.ThriftCodec;
import org.apache.log4j.Logger;
import org.apache.thrift.TBase;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Consumes Apache Thrift messages from a durable queue bound to a fanout exchange.
 */
public abstract class RabbitMQWatcher<T extends TBase<?, ?>> implements Runnable {

    protected final Logger LOG = Logger.getLogger(this.getClass());
    protected final String queueName;
    protected final String exchangeName;
    protected final Channel channel;
    protected final Supplier<T> structor;
    protected final ExecutorService workerPool;

    protected RabbitMQWatcher(String queueName, String exchangeName, Supplier<T> structor) {
        this.queueName = queueName;
        this.exchangeName = exchangeName;
        this.structor = structor;
        this.workerPool = Executors.newFixedThreadPool(32);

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

        this.channel = connectWithRetry(factory, host, port);
    }

    private Channel connectWithRetry(ConnectionFactory factory, String host, int port) {
        int maxAttempts = 30;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                Connection connection = factory.newConnection("watcher-" + queueName);
                Channel ch = connection.createChannel();
                ch.queueDeclare(queueName, true, false, false, null);
                ch.exchangeDeclare(exchangeName, "fanout");
                ch.queueBind(queueName, exchangeName, "");
                LOG.info("Connected RabbitMQ Watcher queue='" + queueName + "' exchange='" + exchangeName + "' at " + host + ":" + port);
                return ch;
            } catch (IOException | TimeoutException e) {
                LOG.warn("Waiting for RabbitMQ (" + queueName + ") attempt " + attempt + "/" + maxAttempts + ": " + e.getMessage());
                try {
                    Thread.sleep(2000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("Interrupted while connecting RabbitMQWatcher", ie);
                }
            }
        }
        throw new RuntimeException("Failed to connect RabbitMQWatcher for queue " + queueName);
    }

    protected abstract void handleMessage(String consumerTag, T message) throws Exception;

    @Override
    public void run() {
        try {
            LOG.info("<--------------- Started " + this.getClass().getSimpleName() + " --------------->");
            DeliverCallback deliverCallback = (consumerTag, delivery) -> {
                byte[] body = delivery.getBody();
                workerPool.execute(() -> {
                    try {
                        T message = ThriftCodec.deserialize(body, structor);
                        handleMessage(consumerTag, message);
                    } catch (Exception e) {
                        LOG.error("Error handling message on queue '" + queueName + "': " + e.getMessage(), e);
                    }
                });
            };
            channel.basicConsume(queueName, true, deliverCallback, consumerTag -> {
            });
        } catch (Exception e) {
            LOG.error("Watcher consume error on queue '" + queueName + "': " + e.getMessage(), e);
        }
    }

    public void setupAndStart() {
        new Thread(this, "watcher-" + queueName).start();
    }
}
