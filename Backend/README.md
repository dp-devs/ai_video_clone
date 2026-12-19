# Magic Video Platform - Spring Boot Microservices

## Folder Structure
- `api-gateway/` (Port 8080): Spring Cloud Gateway with JWT validation and role-based access control.
- `user-service/` (Port 8081): User authentication, User Credit APIs, and Admin Panel APIs.
- `video-generation-service/` (Port 8082): Magic Hour AI integration (`POST /v1/text-to-video`, `GET /v1/video-projects/{id}`, `GET /v1/account`), background status poller, and pluggable `VideoSavePublisher` (currently REST via OpenFeign, ready for Kafka later).
- `video-saving-service/` (Port 8083): Downloads rendered `.mp4` streams from Magic Hour temporary URLs to storage and persists metadata in PostgreSQL.

## Quick Start
1. Run `init.sql` in your PostgreSQL instance to create `user_db`, `video_gen_db`, and `video_save_db`.
2. Export your Magic Hour API key:
   ```bash
   export MAGIC_HOUR_API_KEY="your_magichour_bearer_token"
   ```
3. Build all services from the root folder:
   ```bash
   mvn clean install
   ```
4. Start each microservice (`api-gateway`, `user-service`, `video-generation-service`, `video-saving-service`).
