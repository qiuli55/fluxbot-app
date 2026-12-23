package top.qiuli55.fluxbot.data

import java.util.UUID

/** Cloud account metadata is kept locally; business data is always loaded from the node. */
fun cloudAccountState(id: String, email: String, name: String, initials: String): AccountState =
    AccountState(
        account = Account(
            id = id,
            name = name.ifBlank { email.substringBefore("@") },
            email = email,
            initials = initials.ifBlank { email.take(2).uppercase() },
            plan = "Flux Cloud",
            used = 0,
        ),
        bots = emptyList(),
        settings = Settings(),
        vault = emptyList(),
        connected = emptyList(),
    )

fun newLocalAccountState(email: String, name: String): AccountState {
    val display = name.ifBlank { email.substringBefore("@") }
    return AccountState(
        account = Account(
            id = "acc-${UUID.randomUUID()}",
            name = display,
            email = email,
            initials = display.take(2).uppercase(),
            plan = "Flux Free",
            used = 0,
        ),
        bots = emptyList(),
        settings = Settings(),
        vault = emptyList(),
        connected = emptyList(),
    )
}

fun emptyLocalAccountState(): AccountState = AccountState(
    account = Account("acc-local", "本机账户", "", "本", "本机", 0),
    bots = emptyList(),
    settings = Settings(),
    vault = emptyList(),
    connected = emptyList(),
)

fun emptyAppState(): AppState = AppState(
    accounts = listOf(emptyLocalAccountState()),
    currentId = "acc-local",
    loggedIn = false,
)
