-include .env
export

.PHONY: up down

up: down
	mvn spring-boot:run

down:
	-npx --yes kill-port 8080
