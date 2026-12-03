# syntax=docker/dockerfile:1
# Immagine del frontend: build Vite, poi file statici serviti da nginx.
# VITE_API_URL finisce nel bundle al momento della build (indirizzo del BE visto dal browser);
# vuoto = stesso host da cui il browser ha caricato la pagina, porta 8080.

# ---- Build ----
FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY . .
ARG VITE_API_URL=
ENV VITE_API_URL=$VITE_API_URL
RUN npm run build

# ---- Runtime ----
FROM nginx:1.29-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
