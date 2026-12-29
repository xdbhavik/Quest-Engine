# Runbook: users' own provider keys

Design: [record 0049](../design/decisions/0049-own-provider-keys.md). Never put a key or the secret in a ticket, chat or
log, and do not print `.env`.

## Turning it on

1. Check the provider's terms allow users to give their keys to an application.
2. Create the secret: 32 random bytes, in the form `.env.example` describes. Set it as `USER_KEYS_SECRET_V1` in the
   host's secret store, and keep a second copy somewhere safe and separate from database backups.
3. List the provider in `own-keys.providers` and restart.

**Losing the secret** means every user must enter their keys again. Without it the feature is off.

## Turning it off

Remove the provider from the list and restart. Stored keys stay, unused.

## Changing the secret

1. Add the new secret (`USER_KEYS_SECRET_V2`, and so on) to **every** instance and restart them all.
2. Raise `secret-version` and restart them all.
3. Wait until the logs report no key left on the old version. Only then remove the old secret.

## Deploying V17 and V18

Not safe as a rolling deploy: instances from before 2.4b cannot insert jobs once `V17` has run, and do not clear the
retry delay added by `V18`. **Stop every old instance, then start the new ones.**

## A user's key is suspected to be exposed

Ask them to revoke it at the provider first, then remove it in the app. Removing it here does not revoke it there.

## Backups

Backups hold only encrypted keys. A restore can bring back a key its owner removed; delete those again after restoring
(task 4.7.8).
