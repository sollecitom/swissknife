# Core Domain

Foundational domain types used across all modules: identity (Id, ULID, KSUID, UUID), currency modeling, email addresses, networking (Port, IpAddress), text (Name, CodeName), lifecycle interfaces (Startable, Stoppable, whose shutdown() logs under the component's own name, and `Logger.logShutdown` for components that aren't Stoppable) and the process halter, versioning, and common traits (Identifiable, Timestamped, Contextual, StringSerializable).
