# Socket server

Live updates for riders and drivers, over WebSocket with STOMP. It passes Kafka events on to the users they are about.

Part of a ride-hailing backend built from microservices. [uber-springboot-platform](https://github.com/vdroid1331/uber-springboot-platform) has the overview, the infrastructure and the scripts that start everything.

## WebSocket

Connect to `/ws` (through the gateway: `/driver/ws`). The token is checked when the connection opens. When it expires, the connection closes with code `4401`, and the app refreshes its token and connects again.

| Destination | Who | Purpose |
|---|---|---|
| Subscribe `/user/queue/ride-offers` | Drivers | Offers for this driver only, with the fare and the kind of ride. `open: false` means that the offer is gone |
| Subscribe `/user/queue/ride-status` | Riders and drivers | Every change of their ride, such as a new status or destination. A driver also hears when staff take a ride from them |
| Subscribe `/user/queue/driver-location` | Riders | Where their driver is, and `arrivesAt` |
| Subscribe `/user/queue/ride-chat` | Riders and drivers | Messages between the two sides of a ride |
| Subscribe `/user/queue/payment-status` | Riders and drivers | Whether their ride is paid |
| Subscribe `/user/queue/support-chat` | Riders and drivers | New messages in their support chat. Without a `messageId` it is an unfinished answer of the assistant |
| Subscribe `/user/queue/errors` | Drivers | Why a message was not accepted |
| Send `/app/rideResponse` | Drivers | `{"response": true, "bookingId": 1}` |
| Send `/app/position` | Drivers | `{"latitude": 28.6, "longitude": 77.2}`, at least every 30 seconds while online |

Everything else is refused.

Updates are not stored. After connecting, an app subscribes, loads the current ride from `GET /api/v1/booking/current`, and then ignores updates whose `revision` is not higher.

Several copies can run at once. Each has its own Kafka consumer group, so it sees every event and passes on the ones for users connected to it.

Set `SOCKET_PORT` if another program uses port 3002.

## Run

Java 25 and Docker are needed, and [UberSpringboot-Common](https://github.com/vdroid1331/UberSpringboot-Common) cloned next to this folder as `UberCommon`. It uses Kafka.

```bash
./gradlew build
```

builds it and runs the tests, which start their own containers. To run it with everything else, use `scripts/start-all.sh` in the platform repo. It listens on port 3002.
