// Moonlight Account local (src/account) — identidade por dispositivo, sem backend.
#include "account/account.hpp"
#include "platform/host/host_platform.hpp"
#include "test.hpp"

using namespace ml;

TEST(account_generate_local_id_is_nonempty_and_varies)
{
    std::string a = generateLocalId(1000);
    std::string b = generateLocalId(1000);   // mesmo seed, mas varia por endereço de pilha
    CHECK(!a.empty());
    CHECK(!b.empty());
    std::string c = generateLocalId(2000);
    CHECK(a != c);
}

TEST(account_ensure_initialized_is_idempotent)
{
    host::HostPlatform plat("/tmp/ml_account_test", "assets");
    JsonStore store(plat.fs(), "");
    AccountManager mgr(store);
    mgr.load();
    CHECK(mgr.account().accountId.empty());   // ainda não inicializado

    mgr.ensureInitialized(1000, "Meu PC");
    std::string id1 = mgr.account().accountId;
    std::string dev1 = mgr.account().deviceId;
    CHECK(!id1.empty());
    CHECK(!dev1.empty());
    CHECK_EQ(mgr.account().deviceName, std::string("Meu PC"));

    // Chamar de novo não deve gerar um novo id.
    mgr.ensureInitialized(2000, "Outro nome");
    CHECK_EQ(mgr.account().accountId, id1);
    CHECK_EQ(mgr.account().deviceId, dev1);
}

TEST(account_persists_across_reload)
{
    host::HostPlatform plat("/tmp/ml_account_test2", "assets");
    JsonStore store(plat.fs(), "");

    std::string savedId, savedDevice;
    {
        AccountManager mgr(store);
        mgr.load();
        mgr.ensureInitialized(5000, "PC de Teste");
        mgr.setDisplayName("Denis");
        savedId = mgr.account().accountId;
        savedDevice = mgr.account().deviceId;
    }
    {
        AccountManager mgr2(store);
        mgr2.load();
        CHECK_EQ(mgr2.account().accountId, savedId);
        CHECK_EQ(mgr2.account().deviceId, savedDevice);
        CHECK_EQ(mgr2.account().displayName, std::string("Denis"));
    }
}
