FROM node:20-alpine
WORKDIR /app
ENV NODE_ENV=production
COPY web/package*.json ./
RUN npm ci --omit=dev
COPY web/ ./
# One forms file for both apps: copied from the Android assets.
COPY app/src/main/assets/asha-forms.json ./asha-forms.json
EXPOSE 3000
USER node
CMD ["node","src/server.js"]
