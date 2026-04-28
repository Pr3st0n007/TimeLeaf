import type { FastifyPluginAsync } from 'fastify';
import { AppError, ErrorCodes } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './attachments.service.js';
import type { DbEventAttachment } from './attachments.repo.js';

function toPublic(a: DbEventAttachment) {
  return {
    id: a.id,
    event_id: a.event_id,
    uploaded_by: a.uploaded_by,
    original_name: a.original_name,
    mime_type: a.mime_type,
    size_bytes: typeof a.size_bytes === 'string' ? Number(a.size_bytes) : a.size_bytes,
    checksum_sha256: a.checksum_sha256,
    created_at:
      a.created_at instanceof Date ? a.created_at.toISOString() : (a.created_at as unknown as string),
  };
}

/**
 * RFC 5987 / RFC 6266 friendly Content-Disposition value.
 *  - `filename=` carries an ASCII-safe fallback (non-ASCII chars stripped)
 *  - `filename*=UTF-8''…` carries the full UTF-8 name, percent-encoded
 */
function buildContentDisposition(originalName: string): string {
  const asciiFallback = originalName.replace(/[^\x20-\x7E]+/g, '_').replace(/"/g, '');
  const utf8 = encodeURIComponent(originalName)
    .replace(/['()]/g, (char) => `%${char.charCodeAt(0).toString(16).toUpperCase()}`)
    .replace(/\*/g, '%2A');
  return `attachment; filename="${asciiFallback}"; filename*=UTF-8''${utf8}`;
}

export const attachmentsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  // Upload
  fastify.post<{ Params: { eventId: string } }>(
    '/api/v1/events/:eventId/attachments',
    async (request, reply) => {
      if (!request.isMultipart()) {
        return reply.status(400).send({
          data: null,
          error: {
            code: ErrorCodes.VALIDATION_ERROR,
            message: 'Request must be multipart/form-data',
          },
        });
      }

      try {
        const file = await request.file();
        if (!file) {
          return reply.status(400).send({
            data: null,
            error: { code: ErrorCodes.VALIDATION_ERROR, message: 'No file provided' },
          });
        }

        const attachment = await service.uploadAttachment({
          eventId: request.params.eventId,
          userId: request.user.sub,
          originalName: file.filename,
          mimeType: file.mimetype,
          data: file.file,
        });

        return reply.status(201).send({ data: toPublic(attachment), error: null });
      } catch (err) {
        if (err instanceof AppError) {
          return reply
            .status(err.statusCode)
            .send({ data: null, error: { code: err.code, message: err.message } });
        }
        // Surface @fastify/multipart validation errors with accurate status codes/messages.
        const code = (err as { code?: string }).code;
        if (code === 'FST_REQ_FILE_TOO_LARGE') {
          return reply.status(413).send({
            data: null,
            error: { code: ErrorCodes.VALIDATION_ERROR, message: 'File too large' },
          });
        }
        if (code === 'FST_FILES_LIMIT') {
          return reply.status(400).send({
            data: null,
            error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Too many files' },
          });
        }
        throw err;
      }
    },
  );

  // List
  fastify.get<{ Params: { eventId: string } }>(
    '/api/v1/events/:eventId/attachments',
    async (request, reply) => {
      try {
        const attachments = await service.listAttachments(
          request.params.eventId,
          request.user.sub,
        );
        return reply.send({ data: attachments.map(toPublic), error: null });
      } catch (err) {
        if (err instanceof AppError) {
          return reply
            .status(err.statusCode)
            .send({ data: null, error: { code: err.code, message: err.message } });
        }
        throw err;
      }
    },
  );

  // Download
  fastify.get<{ Params: { eventId: string; attachmentId: string } }>(
    '/api/v1/events/:eventId/attachments/:attachmentId/download',
    async (request, reply) => {
      try {
        const { attachment, stream, size } = await service.getAttachmentForDownload(
          request.params.eventId,
          request.params.attachmentId,
          request.user.sub,
        );
        // Defence in depth: even though uploads with denylisted extensions are
        // rejected, force `application/octet-stream` for any such file we end
        // up serving so the browser never tries to render or execute it.
        const contentType = service.shouldForceBinaryDownload(attachment.original_name)
          ? 'application/octet-stream'
          : attachment.mime_type;
        reply
          .header('Content-Type', contentType)
          .header('Content-Length', String(size))
          .header('Content-Disposition', buildContentDisposition(attachment.original_name))
          .header('X-Content-Type-Options', 'nosniff')
          .header('Cache-Control', 'private, no-store');
        return reply.send(stream);
      } catch (err) {
        if (err instanceof AppError) {
          return reply
            .status(err.statusCode)
            .send({ data: null, error: { code: err.code, message: err.message } });
        }
        throw err;
      }
    },
  );

  // Delete (soft)
  fastify.delete<{ Params: { eventId: string; attachmentId: string } }>(
    '/api/v1/events/:eventId/attachments/:attachmentId',
    async (request, reply) => {
      try {
        await service.deleteAttachment(
          request.params.eventId,
          request.params.attachmentId,
          request.user.sub,
        );
        return reply.send({ data: { message: 'Attachment deleted' }, error: null });
      } catch (err) {
        if (err instanceof AppError) {
          return reply
            .status(err.statusCode)
            .send({ data: null, error: { code: err.code, message: err.message } });
        }
        throw err;
      }
    },
  );
};
