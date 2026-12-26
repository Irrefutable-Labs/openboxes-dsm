package org.pih.warehouse.dsm

import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

import com.google.protobuf.ByteString
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dsm.types.proto.AmountDirection
import dsm.types.proto.ArgPack
import dsm.types.proto.Envelope
import dsm.types.proto.IngressRequest
import dsm.types.proto.IngressResponse
import dsm.types.proto.StorageSyncResponse
import dsm.types.proto.TransactionInfo
import dsm.types.proto.TransactionType
import dsm.types.proto.WalletHistoryResponse
import grails.testing.gorm.DataTest
import grails.testing.services.ServiceUnitTest
import org.pih.warehouse.core.Location
import org.pih.warehouse.product.Product
import spock.lang.Specification
import spock.lang.Timeout

/** What a receiving screen waits for, against a host standing in on a loopback port whose inbox sync does not finish. */
@Timeout(30)
class DsmInboundCustodySpec extends Specification implements ServiceUnitTest<DsmCustodyService>, DataTest {

    private static final String ACCOUNT = device(1)
    private static final String PARTNER = device(3)
    private static final String MEMO = "openboxes:shipment:834JBY"

    HttpServer host
    def workers = Executors.newCachedThreadPool()
    List<String> asked = new CopyOnWriteArrayList<String>()
    CountDownLatch syncStarted = new CountDownLatch(1)
    CountDownLatch syncMayEnd = new CountDownLatch(1)
    DsmHostClient client

    private static String device(int fill) {
        byte[] bytes = new byte[32]
        Arrays.fill(bytes, (byte) fill)
        return Base32Crockford.encode(bytes)
    }

    void setupSpec() {
        mockDomains(Location, Product, DsmWarehouseAccount, DsmConnection, DsmProductToken, DsmCustodyToken,
                DsmCustodyTransfer, DsmWallet)
    }

    void setup() {
        host = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
        host.executor = workers
        host.createContext("/ingress") { HttpExchange exchange -> answer(exchange) }
        host.start()
        File dataDir = Files.createTempDirectory("dsm-host").toFile()
        new File(dataDir, DsmHostClient.INGRESS_TOKEN_FILE).text = "test"
        client = new DsmHostClient("http://127.0.0.1:${host.address.port}".toString(), dataDir)
        service.dsmAccountService = Stub(DsmAccountService) { clientFor(_) >> client }

        Location here = new Location(name: "Lakeside").save(validate: false)
        Location there = new Location(name: "Northgate").save(validate: false)
        Product product = new Product(name: "Amoxicillin", productCode: "AMX500").save(validate: false)
        DsmWarehouseAccount account = new DsmWarehouseAccount(location: here, deviceId: ACCOUNT).save(validate: false)
        new DsmConnection(account: account, peerDeviceId: PARTNER, peerLocation: there).save(validate: false)
        new DsmProductToken(product: product, ticker: "AMX500").save(validate: false, flush: true)
    }

    void cleanup() {
        syncMayEnd.countDown()
        host.stop(0)
        workers.shutdownNow()
        client.dataDir.deleteDir()
    }

    private void answer(HttpExchange exchange) {
        IngressRequest request = IngressRequest.parseFrom(exchange.requestBody.bytes)
        String method = request.hasRouterInvoke() ? request.routerInvoke.method : request.routerQuery.method
        asked << method
        byte[] ok
        switch (method) {
            case "storage.sync":
                syncStarted.countDown()
                syncMayEnd.await(8, TimeUnit.SECONDS)
                ok = framed(Envelope.newBuilder().setStorageSyncResponse(StorageSyncResponse.newBuilder().setSuccess(true)))
                break
            case "wallet.history":
                ok = framed(Envelope.newBuilder().setWalletHistoryResponse(
                        WalletHistoryResponse.newBuilder().addTransactions(credited())))
                break
            case "inbox.resume":
                // As the host answers it: an empty pack, not an envelope.
                ok = ArgPack.newBuilder().build().toByteArray()
                break
            default:
                throw new IllegalStateException("the screen asked the host for ${method}")
        }
        byte[] body = IngressResponse.newBuilder().setOkBytes(ByteString.copyFrom(ok)).build().toByteArray()
        exchange.sendResponseHeaders(200, body.length)
        exchange.responseBody.withStream { OutputStream out -> out.write(body) }
    }

    private static byte[] framed(Envelope.Builder envelope) {
        ByteArrayOutputStream out = new ByteArrayOutputStream()
        out.write(0x03)
        envelope.build().writeTo(out)
        return out.toByteArray()
    }

    private static TransactionInfo credited() {
        return TransactionInfo.newBuilder()
                .setId("row-1")
                .setTxType(TransactionType.TX_TYPE_ONLINE)
                .setDirection(AmountDirection.AMOUNT_DIRECTION_CREDIT)
                .setFromDeviceId(ByteString.copyFrom(Base32Crockford.decodeId32(PARTNER, "from")))
                .setTokenId("AMX500")
                .setAmount(120L)
                .setMemo(MEMO)
                .build()
    }

    void 'the goods the account holds are shown without waiting for an inbox sync'() {
        when:
        List<Map> arriving = service.inboundCustody()

        then:
        arriving*.memo == [MEMO]
        arriving[0].units == 120L
        arriving[0].originName == "Northgate"
        !("storage.sync" in asked)
    }

    void 'the goods are shown while another call is changing the account'() {
        given: 'a sync that holds the account'
        workers.submit({ client.invokeQuietly("storage.sync", StorageSyncResponse.defaultInstance) } as Runnable)
        assert syncStarted.await(10, TimeUnit.SECONDS)

        expect:
        service.inboundCustody()*.memo == [MEMO]
    }

    void 'the host is told to look at its inbox, once however many screens ask together'() {
        when:
        3.times { service.inboundCustody() }

        then:
        asked.count { String method -> method == "inbox.resume" } == 1
    }

    void 'measuring the books still takes the inboxes in first, to the end'() {
        given:
        syncMayEnd.countDown()

        when:
        service.takeInInboxes()

        then:
        asked == ["storage.sync"]
    }
}
