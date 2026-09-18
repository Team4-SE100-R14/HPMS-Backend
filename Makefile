.PHONY: up down

up:
	mvn spring-boot:run

down:
	-npx --yes kill-port 8080
