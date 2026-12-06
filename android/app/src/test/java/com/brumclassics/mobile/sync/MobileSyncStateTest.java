package com.brumclassics.mobile.sync;

public final class MobileSyncStateTest {
    public static void main(String[] args) {
        MobileSyncState.Summary value = MobileSyncState.summarize("offline", true, 42, 3, 1_000L);
        if (!"Dados salvos no aparelho".equals(value.title)) throw new AssertionError("Estado offline ambíguo.");
        if (!value.detail.contains("3 alteração")) throw new AssertionError("Fila pendente não exibida.");
        if (!"Reconexão automática ativa".equals(value.action)) throw new AssertionError("Reconexão não informada.");
        MobileSyncState.Summary connected = MobileSyncState.summarize("connected", true, 12, 0, System.currentTimeMillis());
        if (!"Tudo sincronizado".equals(connected.title) || !connected.healthy) throw new AssertionError("Estado conectado incorreto.");

        // Decoupled PC connection dot (42e54a7 parity)
        assertDot(MobileSyncState.ConnectionDotState.GREEN, MobileSyncState.resolveConnectionDot("connected", true));
        assertDot(MobileSyncState.ConnectionDotState.GREEN, MobileSyncState.resolveConnectionDot("caching", true));
        assertDot(MobileSyncState.ConnectionDotState.GREEN, MobileSyncState.resolveConnectionDot(" Connected ", true));
        assertDot(MobileSyncState.ConnectionDotState.AMBER, MobileSyncState.resolveConnectionDot("connecting", true));
        assertDot(MobileSyncState.ConnectionDotState.AMBER, MobileSyncState.resolveConnectionDot("syncing", true));
        assertDot(MobileSyncState.ConnectionDotState.RED, MobileSyncState.resolveConnectionDot("offline", true));
        assertDot(MobileSyncState.ConnectionDotState.RED, MobileSyncState.resolveConnectionDot("error", true));
        assertDot(MobileSyncState.ConnectionDotState.RED, MobileSyncState.resolveConnectionDot("", true));
        assertDot(MobileSyncState.ConnectionDotState.RED, MobileSyncState.resolveConnectionDot(null, true));
        assertDot(MobileSyncState.ConnectionDotState.RED, MobileSyncState.resolveConnectionDot("connected", false));
        assertDot(MobileSyncState.ConnectionDotState.RED, MobileSyncState.resolveConnectionDot("syncing", false));

        // Connection dot remains GREEN even while secondary saves/notes are pending
        MobileSyncState.Summary withPending = MobileSyncState.summarize("connected", true, 42, 4, System.currentTimeMillis());
        if (withPending.healthy) throw new AssertionError("Pending count should keep summary unhealthy.");
        assertDot(MobileSyncState.ConnectionDotState.GREEN, MobileSyncState.resolveConnectionDot("connected", true));

        System.out.println("MobileSyncStateTest: OK");
    }

    private static void assertDot(MobileSyncState.ConnectionDotState expected, MobileSyncState.ConnectionDotState actual) {
        if (expected != actual) {
            throw new AssertionError("Esperado dot " + expected + ", recebido " + actual);
        }
    }
}
